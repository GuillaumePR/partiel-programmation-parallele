package com.traffic.model;

import java.util.Collections;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Représente une case de la grille de simulation.
 *
 * Mécanismes de synchronisation utilisés selon le type :
 *  - NORMAL  → ReentrantLock (mutex binaire) : accès exclusif à la case.
 *  - INTERSECTION → Semaphore(n) : n voitures autorisées simultanément (n ≥ 1).
 *  - UNPROTECTED → aucun verrou : accès concurrent non contrôlé → collisions possibles.
 *  - GARAGE → ReentrantLock : accès exclusif + suivi des voitures passées.
 */
public class GridCell {

    private final int row;
    private final int col;
    private final CellType type;

    // --- Synchronisation NORMAL / GARAGE ---
    // ReentrantLock garantit l'exclusion mutuelle sur la case.
    private final ReentrantLock lock;

    // --- Synchronisation INTERSECTION ---
    // Le Semaphore limite le nombre de voitures simultanées.
    private final Semaphore semaphore;

    // Ensemble thread-safe des IDs de voitures actuellement sur cette case.
    // ConcurrentHashMap.newKeySet() permet des lectures/écritures concurrentes sans deadlock.
    private final Set<Integer> occupants = Collections.newSetFromMap(new ConcurrentHashMap<>());

    // Nombre de collisions survenues sur cette case (volatile pour visibilité cross-thread)
    private volatile int localCollisionCount = 0;

    /**
     * @param row     ligne dans la grille
     * @param col     colonne dans la grille
     * @param type    type de case (détermine la stratégie de synchronisation)
     * @param semCapacity capacité du sémaphore pour les INTERSECTION (ignoré sinon)
     */
    public GridCell(int row, int col, CellType type, int semCapacity) {
        this.row = row;
        this.col = col;
        this.type = type;

        // Initialisation conditionnelle des primitives de synchronisation
        if (type == CellType.NORMAL || type == CellType.GARAGE) {
            this.lock = new ReentrantLock(true); // fairness=true pour éviter la famine
            this.semaphore = null;
        } else if (type == CellType.INTERSECTION) {
            this.lock = null;
            // fair=true : les threads attendent dans l'ordre d'arrivée (équité)
            this.semaphore = new Semaphore(semCapacity, true);
        } else {
            // UNPROTECTED : aucun mécanisme
            this.lock = null;
            this.semaphore = null;
        }
    }

    /**
     * Tente d'entrer dans la case.
     * - NORMAL/GARAGE : acquiert le ReentrantLock (bloquant).
     * - INTERSECTION : acquiert un permit du Semaphore (bloquant).
     * - UNPROTECTED : accès immédiat sans synchronisation → condition de course possible.
     *
     * @param carId identifiant de la voiture
     * @return true si la case est occupée par d'autres voitures (collision détectée)
     * @throws InterruptedException si le thread est interrompu pendant l'attente
     */
    public boolean enter(int carId) throws InterruptedException {
        switch (type) {
            case NORMAL, GARAGE -> {
                // Acquisition du mutex : bloque jusqu'à ce que la case soit libre
                lock.lockInterruptibly();
                occupants.add(carId);
                return false; // pas de collision possible avec mutex
            }
            case INTERSECTION -> {
                // Acquisition d'un permit : bloque si tous les permits sont utilisés
                semaphore.acquire();
                occupants.add(carId);
                // Collision si d'autres voitures sont présentes (> 1 en même temps)
                return occupants.size() > 1;
            }
            case UNPROTECTED -> {
                // Aucun verrou : race condition intentionnelle
                occupants.add(carId);
                boolean collision = occupants.size() > 1;
                if (collision) {
                    localCollisionCount++; // non atomique → peut lui-même subir des races
                }
                return collision;
            }
        }
        return false;
    }

    /**
     * Tentative d'entrée NON-BLOQUANTE dans la case.
     *
     * Retourne immédiatement sans attendre si la case est verrouillée par une autre voiture.
     * Cela permet à la voiture de changer de direction plutôt que de se bloquer,
     * évitant ainsi les deadlocks par attente circulaire.
     *
     * - NORMAL/GARAGE : tryLock() avec timeout court (0 ms) → retourne false si occupé.
     * - INTERSECTION   : tryAcquire() → retourne false si plus de permit disponible.
     * - UNPROTECTED    : toujours accepté (accès immédiat, collision possible).
     *
     * @param carId identifiant de la voiture
     * @return EnterResult.BLOCKED si la case est prise (changer de direction),
     *         EnterResult.OK si entrée réussie sans collision,
     *         EnterResult.COLLISION si entrée réussie mais collision détectée (UNPROTECTED)
     */
    public EnterResult tryEnter(int carId) throws InterruptedException {
        switch (type) {
            case NORMAL, GARAGE -> {
                // tryLock(0) : tente d'acquérir le verrou sans attendre.
                // Si la case est occupée, retourne immédiatement BLOCKED.
                if (!lock.tryLock(0, TimeUnit.MILLISECONDS)) {
                    return EnterResult.BLOCKED; // case occupée → changer de direction
                }
                occupants.add(carId);
                return EnterResult.OK;
            }
            case INTERSECTION -> {
                // tryAcquire() : non-bloquant, échoue si tous les permits sont utilisés.
                if (!semaphore.tryAcquire()) {
                    return EnterResult.BLOCKED;
                }
                occupants.add(carId);
                return occupants.size() > 1 ? EnterResult.COLLISION : EnterResult.OK;
            }
            case UNPROTECTED -> {
                // Toujours accessible – collision possible
                occupants.add(carId);
                boolean collision = occupants.size() > 1;
                if (collision) localCollisionCount++;
                return collision ? EnterResult.COLLISION : EnterResult.OK;
            }
        }
        return EnterResult.OK;
    }

    /** Résultat d'une tentative d'entrée non-bloquante sur une case. */
    public enum EnterResult {
        OK,        // entrée réussie, pas de collision
        COLLISION, // entrée réussie, mais collision (case non protégée)
        BLOCKED    // case occupée, la voiture doit changer de direction
    }

    /**
     * Quitte la case et libère la ressource de synchronisation associée.
     *
     * @param carId identifiant de la voiture quittant la case
     */
    public void leave(int carId) {
        occupants.remove(carId);
        switch (type) {
            case NORMAL, GARAGE -> {
                // Libération du mutex si cette case est actuellement verrouillée
                if (lock.isHeldByCurrentThread()) {
                    lock.unlock();
                }
            }
            case INTERSECTION -> {
                // Restitution d'un permit au sémaphore
                semaphore.release();
            }
            case UNPROTECTED -> {
                // Rien à libérer
            }
        }
    }

    // --- Getters ---

    public int getRow() { return row; }
    public int getCol() { return col; }
    public CellType getType() { return type; }
    public Set<Integer> getOccupants() { return Collections.unmodifiableSet(occupants); }
    public int getLocalCollisionCount() { return localCollisionCount; }
    public int getOccupantCount() { return occupants.size(); }
}
