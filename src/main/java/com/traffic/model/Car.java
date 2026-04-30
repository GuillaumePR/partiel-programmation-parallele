package com.traffic.model;

import com.traffic.controller.SimulationController;
import com.traffic.model.GridCell.EnterResult;

import java.awt.Color;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Voiture : chaque instance est un Thread indépendant.
 *
 * Cycle de vie :
 *  1. Se déplace aléatoirement sur la grille case par case.
 *  2. Tente d'entrer dans la case de destination via tryEnter() (non-bloquant).
 *     → Si la case est BLOQUÉE, essaie les autres directions disponibles (mélangées aléatoirement).
 *     → Si toutes les directions sont bloquées, attend un court délai et réessaie.
 *     → Ce mécanisme évite les deadlocks par attente circulaire.
 *  3. Libère la case courante via GridCell.leave().
 *  4. Si la case est UNPROTECTED et qu'il y a collision → reçoit des dégâts.
 *  5. Si HP ≤ 0 → le thread se termine (voiture détruite).
 *  6. Si passage par le garage → notifie le contrôleur.
 *
 * Anti-deadlock :
 *  - tryEnter() ne bloque jamais sur un mutex/sémaphore occupé.
 *  - La voiture explore toutes les directions libres avant d'attendre.
 *  - Attente courte et aléatoire (jitter) si tout est bloqué, pour casser
 *    les situations de livelock symétrique (deux voitures qui s'imitent).
 *
 * Synchronisation :
 *  - AtomicInteger pour hp (thread-safe sans verrou).
 *  - volatile pour row/col (visibilité entre threads pour l'affichage).
 *  - La pause est gérée via un objet partagé (SimulationController.pauseLock).
 */
public class Car implements Runnable {

    // Compteur statique atomique pour générer des IDs uniques sans synchronisation explicite
    private static final AtomicInteger ID_COUNTER = new AtomicInteger(0);

    // Nombre max de tentatives de déplacement avant d'attendre (anti-livelock)
    private static final int MAX_MOVE_ATTEMPTS = 8;

    private final int id;
    private final SimulationGrid grid;
    private final SimulationController controller;

    // Position courante – volatile pour garantir la visibilité aux threads de rendu
    private volatile int row;
    private volatile int col;

    // Points de vie – AtomicInteger pour les mises à jour thread-safe (decrementAndGet)
    private final AtomicInteger hp;

    private final int maxHp;
    private volatile boolean destroyed = false;
    private volatile boolean visitedGarage = false;

    private final Color color;
    private final Random random = new Random();

    // Référence à la case actuellement occupée (pour libération lors de la destruction)
    private volatile GridCell currentCell = null;

    private static final Color[] CAR_COLORS = {
        Color.RED, Color.BLUE, Color.ORANGE, Color.GREEN,
        new Color(128, 0, 128), new Color(0, 128, 128),
        new Color(200, 100, 0), new Color(0, 80, 200)
    };

    public Car(SimulationGrid grid, SimulationController controller, int startRow, int startCol, int maxCollisions) {
        this.id = ID_COUNTER.incrementAndGet();
        this.grid = grid;
        this.controller = controller;
        this.row = startRow;
        this.col = startCol;
        this.maxHp = maxCollisions;
        this.hp = new AtomicInteger(maxCollisions);
        this.color = CAR_COLORS[id % CAR_COLORS.length];
    }

    @Override
    public void run() {
        try {
            // Occuper la case de départ (tryEnter en boucle jusqu'au succès)
            GridCell startCell = grid.getCell(row, col);
            while (startCell.tryEnter(id) == EnterResult.BLOCKED) {
                Thread.sleep(20 + random.nextInt(30));
            }
            currentCell = startCell;
            checkGarage(startCell);

            // Boucle principale : déplacement tant que la voiture est vivante
            while (!destroyed && !Thread.currentThread().isInterrupted()) {

                // --- Gestion de la PAUSE ---
                // Attente sur le monitor du contrôleur si la simulation est en pause.
                // Utilisation de synchronized + wait() : mécanisme de coordination inter-threads.
                synchronized (controller.getPauseLock()) {
                    while (controller.isPaused()) {
                        controller.getPauseLock().wait(); // libère le verrou pendant l'attente
                    }
                }

                // Délai selon la vitesse de simulation (contrôle du rythme des threads)
                Thread.sleep(controller.getCarDelayMs());

                // --- Tentative de déplacement avec changement de direction si bloqué ---
                GridCell nextCell = findAndEnterNextCell();

                if (nextCell == null) {
                    // Toutes les directions sont bloquées (situation rare mais possible).
                    // Attente avec jitter aléatoire pour éviter le livelock symétrique :
                    // si deux voitures face à face réessaient exactement au même rythme,
                    // elles resteraient bloquées indéfiniment sans ce délai aléatoire.
                    Thread.sleep(30 + random.nextInt(80));
                    continue;
                }

                // --- Libération de l'ancienne case ---
                GridCell oldCell = currentCell;
                currentCell = nextCell;
                // Mise à jour volatile de la position (visible immédiatement par l'EDT)
                row = nextCell.getRow();
                col = nextCell.getCol();

                if (oldCell != null) {
                    oldCell.leave(id); // restitue le verrou/sémaphore/rien selon le type
                }

                // Vérifier si la voiture est passée par le garage
                checkGarage(nextCell);
            }

        } catch (InterruptedException e) {
            // Interruption normale lors de l'arrêt de la simulation
            Thread.currentThread().interrupt();
        } finally {
            // Libération de la case courante en cas de sortie inattendue
            if (currentCell != null) {
                currentCell.leave(id);
                currentCell = null;
            }
        }
    }

    /**
     * Cherche une case accessible et y entre via tryEnter() (non-bloquant).
     *
     * Stratégie anti-deadlock :
     *  1. Récupère toutes les cases voisines valides.
     *  2. Les mélange aléatoirement (évite que toutes les voitures préfèrent la même direction).
     *  3. Tente tryEnter() sur chacune dans l'ordre mélangé.
     *  4. À la première case accessible, entre dedans et retourne la référence.
     *  5. Si toutes sont bloquées, retourne null → la voiture attend et réessaiera.
     *
     * @return la GridCell dans laquelle la voiture est entrée, ou null si tout est bloqué
     */
    private GridCell findAndEnterNextCell() throws InterruptedException {
        List<int[]> neighbors = getValidNeighbors();

        // Mélange aléatoire : chaque voiture explore les directions dans un ordre différent,
        // ce qui brise les symétries qui causent les livelocks.
        Collections.shuffle(neighbors, random);

        for (int[] pos : neighbors) {
            GridCell candidate = grid.getCell(pos[0], pos[1]);
            EnterResult result = candidate.tryEnter(id);

            if (result == EnterResult.BLOCKED) {
                continue; // case occupée → essayer la direction suivante
            }

            // Entrée réussie (OK ou COLLISION)
            if (result == EnterResult.COLLISION) {
                int remaining = hp.decrementAndGet();
                controller.onCollision(this, candidate);

                if (remaining <= 0) {
                    // Voiture détruite : libérer la nouvelle case, laisser l'ancienne
                    // se libérer dans le finally du run()
                    candidate.leave(id);
                    GridCell prev = currentCell;
                    if (prev != null) {
                        prev.leave(id);
                        currentCell = null;
                    }
                    destroyed = true;
                    controller.onCarDestroyed(this);
                    return null; // signal de destruction
                }
            }

            return candidate; // mouvement réussi
        }

        return null; // toutes les directions sont bloquées
    }


    /**
     * Retourne la liste des cases voisines valides (dans les limites de la grille).
     */
    private List<int[]> getValidNeighbors() {
        int[][] directions = {{-1,0},{1,0},{0,-1},{0,1}};
        List<int[]> valid = new ArrayList<>();
        for (int[] d : directions) {
            int nr = row + d[0];
            int nc = col + d[1];
            if (nr >= 0 && nr < grid.getRows() && nc >= 0 && nc < grid.getCols()) {
                valid.add(new int[]{nr, nc});
            }
        }
        return valid;
    }

    /**
     * Vérifie si la case est le garage et notifie le contrôleur si c'est la première visite.
     */
    private void checkGarage(GridCell cell) {
        if (!visitedGarage && cell.getType() == CellType.GARAGE) {
            visitedGarage = true;
            controller.onGarageVisit(this);
        }
    }

    // --- Getters ---
    public int getId()              { return id; }
    public int getRow()             { return row; }
    public int getCol()             { return col; }
    public int getHp()              { return hp.get(); }
    public int getMaxHp()           { return maxHp; }
    public boolean isDestroyed()    { return destroyed; }
    public boolean hasVisitedGarage() { return visitedGarage; }
    public Color getColor()         { return color; }
}
