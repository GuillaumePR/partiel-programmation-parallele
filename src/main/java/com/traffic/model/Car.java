package com.traffic.model;

import com.traffic.controller.SimulationController;

import java.awt.Color;
import java.util.Random;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Voiture : chaque instance est un Thread indépendant.
 *
 * Cycle de vie :
 *  1. Se déplace aléatoirement sur la grille case par case.
 *  2. Acquiert la case de destination via GridCell.enter() (mécanisme selon type).
 *  3. Libère la case courante via GridCell.leave().
 *  4. Si la case est UNPROTECTED et qu'il y a collision → reçoit des dégâts.
 *  5. Si HP ≤ 0 → le thread se termine (voiture détruite).
 *  6. Si passage par le garage → notifie le contrôleur.
 *
 * Synchronisation :
 *  - AtomicInteger pour hp (thread-safe sans verrou).
 *  - volatile pour row/col (visibilité entre threads pour l'affichage).
 *  - La pause est gérée via un objet partagé (SimulationController.pauseLock).
 */
public class Car implements Runnable {

    // Compteur statique atomique pour générer des IDs uniques sans synchronisation explicite
    private static final AtomicInteger ID_COUNTER = new AtomicInteger(0);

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
            // Occuper la case de départ
            GridCell startCell = grid.getCell(row, col);
            startCell.enter(id);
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
                int delay = controller.getCarDelayMs();
                Thread.sleep(delay);

                // Calcul de la prochaine case (mouvement aléatoire parmi les 4 directions)
                int[] next = chooseNextCell();
                int nextRow = next[0];
                int nextCol = next[1];

                GridCell nextCell = grid.getCell(nextRow, nextCol);

                // --- Entrée dans la prochaine case ---
                // enter() applique le mécanisme de synchronisation adapté au type de case
                boolean collision = nextCell.enter(id);

                if (collision) {
                    // Collision détectée sur une case non protégée (ou intersection chargée)
                    // decrementAndGet() est atomique : pas de race condition sur hp
                    int remaining = hp.decrementAndGet();
                    controller.onCollision(this, nextCell);

                    if (remaining <= 0) {
                        // La voiture est détruite : libérer les deux cases et terminer
                        nextCell.leave(id);
                        GridCell prev = currentCell;
                        if (prev != null) prev.leave(id);
                        currentCell = null;
                        destroyed = true;
                        controller.onCarDestroyed(this);
                        return;
                    }
                }

                // --- Libération de l'ancienne case ---
                GridCell oldCell = currentCell;
                currentCell = nextCell;
                row = nextRow;
                col = nextCol;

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
     * Choisit aléatoirement la prochaine case parmi les 4 voisines valides.
     * Les bords de la grille agissent comme des murs (la voiture rebondit).
     */
    private int[] chooseNextCell() {
        int[][] directions = {{-1,0},{1,0},{0,-1},{0,1}};
        java.util.List<int[]> valid = new java.util.ArrayList<>();
        for (int[] d : directions) {
            int nr = row + d[0];
            int nc = col + d[1];
            if (nr >= 0 && nr < grid.getRows() && nc >= 0 && nc < grid.getCols()) {
                valid.add(new int[]{nr, nc});
            }
        }
        return valid.get(random.nextInt(valid.size()));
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
    public int getId() { return id; }
    public int getRow() { return row; }
    public int getCol() { return col; }
    public int getHp() { return hp.get(); }
    public int getMaxHp() { return maxHp; }
    public boolean isDestroyed() { return destroyed; }
    public boolean hasVisitedGarage() { return visitedGarage; }
    public Color getColor() { return color; }
}
