package com.traffic.controller;

import com.traffic.model.Car;
import com.traffic.model.GridCell;
import com.traffic.model.SimulationGrid;

import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

/**
 * Contrôleur central de la simulation.
 *
 * Responsabilités :
 *  - Gérer le cycle de vie des threads de voitures via un ExecutorService.
 *  - Maintenir les compteurs de collisions/destructions avec des AtomicInteger.
 *  - Gérer la pause/reprise via un objet moniteur partagé (pauseLock).
 *  - Suivre les passages au garage via un ConcurrentHashMap et une CyclicBarrier
 *    virtuelle (logique manuelle pour flexibilité).
 *  - Notifier l'interface graphique des événements (pattern Observer via Consumer).
 */
public class SimulationController {

    // --- Paramètres de simulation (volatile pour visibilité cross-thread) ---
    private volatile int carDelayMs = 300;
    private volatile int maxCollisionsBeforeDestroy = 3;
    private volatile int intersectionCount = 5;
    private volatile int unprotectedCount = 5;
    private volatile int semaphoreCapacity = 2;

    // --- Grille ---
    private SimulationGrid grid;
    private static final int GRID_ROWS = 10;
    private static final int GRID_COLS = 10;

    // --- Threads des voitures ---
    // ExecutorService avec pool illimité : chaque voiture est un thread dédié
    // CachedThreadPool réutilise les threads terminés pour les nouvelles voitures
    private ExecutorService executor;

    // Liste thread-safe des voitures actives
    private final List<Car> activeCars = Collections.synchronizedList(new ArrayList<>());

    // Map thread-safe : carId → Future (pour pouvoir interrompre les threads individuellement)
    private final ConcurrentHashMap<Integer, Future<?>> carFutures = new ConcurrentHashMap<>();

    // --- Compteurs thread-safe ---
    // AtomicInteger évite les races conditions sur les compteurs partagés
    private final AtomicInteger totalCollisions = new AtomicInteger(0);
    private final AtomicInteger totalDestroyed = new AtomicInteger(0);

    // --- Garage tracking ---
    // Set thread-safe des IDs de voitures ayant visité le garage
    private final Set<Integer> carsVisitedGarage = ConcurrentHashMap.newKeySet();
    // Indique si toutes les voitures actives sont passées par le garage au moins une fois
    private volatile boolean allVisitedGarage = false;

    // --- Pause/Reprise ---
    // Objet moniteur utilisé avec wait()/notifyAll() pour suspendre/reprendre les threads voitures
    // C'est un pattern producteur/consommateur simplifié
    private final Object pauseLock = new Object();
    private volatile boolean paused = false;

    // --- Callbacks vers l'interface graphique ---
    private Consumer<Void> onUpdate;
    private Consumer<String> onLog;

    // Indique si la simulation est démarrée
    private volatile boolean running = false;

    public SimulationController() {}

    /**
     * Démarre une nouvelle simulation.
     * Crée la grille, l'executor et lance les voitures initiales.
     *
     * @param initialCars nombre de voitures au démarrage
     */
    public void start(int initialCars) {
        if (running) stop();

        // Réinitialisation des compteurs
        totalCollisions.set(0);
        totalDestroyed.set(0);
        carsVisitedGarage.clear();
        allVisitedGarage = false;
        activeCars.clear();
        carFutures.clear();
        paused = false;

        // Création de la grille avec la disposition choisie
        grid = new SimulationGrid(GRID_ROWS, GRID_COLS, intersectionCount, unprotectedCount, semaphoreCapacity);

        // ExecutorService : pool de threads géré (création/réutilisation automatique)
        executor = Executors.newCachedThreadPool(r -> {
            Thread t = new Thread(r);
            t.setDaemon(true); // threads démons : s'arrêtent quand la JVM se ferme
            return t;
        });

        running = true;

        // Lancement des voitures initiales
        for (int i = 0; i < initialCars; i++) {
            spawnCar();
        }

        notifyUpdate();
    }

    /**
     * Arrête la simulation : interrompt tous les threads et attend leur terminaison.
     */
    public void stop() {
        running = false;

        // Réveil des threads en pause avant de les interrompre (sinon deadlock sur wait())
        synchronized (pauseLock) {
            paused = false;
            pauseLock.notifyAll();
        }

        if (executor != null) {
            executor.shutdownNow(); // envoie InterruptedException à tous les threads
            try {
                executor.awaitTermination(2, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }

        activeCars.clear();
        carFutures.clear();
        notifyUpdate();
    }

    /**
     * Crée et lance une nouvelle voiture (thread).
     * La position de départ est choisie aléatoirement.
     */
    public void spawnCar() {
        if (!running || grid == null) return;

        Random rand = new Random();
        int r = rand.nextInt(grid.getRows() - 1); // éviter la case garage
        int c = rand.nextInt(grid.getCols() - 1);

        Car car = new Car(grid, this, r, c, maxCollisionsBeforeDestroy);
        activeCars.add(car);

        // Soumission du Runnable à l'ExecutorService → création d'un thread dédié
        Future<?> future = executor.submit(car);
        carFutures.put(car.getId(), future);

        notifyUpdate();
    }

    /**
     * Supprime les voitures détruites de la liste active.
     * Appelé périodiquement par le timer de rafraîchissement de l'UI.
     */
    public void cleanupDestroyedCars() {
        // Suppression des voitures marquées comme détruites
        activeCars.removeIf(Car::isDestroyed);
        // Suppression des futures terminées
        carFutures.entrySet().removeIf(e -> e.getValue().isDone());
    }

    // =========================================================================
    // Callbacks appelés depuis les threads voitures (thread-safe)
    // =========================================================================

    /**
     * Appelé par une voiture lors d'une collision.
     * Incrémente le compteur global atomiquement.
     */
    public void onCollision(Car car, GridCell cell) {
        // AtomicInteger.incrementAndGet() est non-bloquant et thread-safe
        totalCollisions.incrementAndGet();
        if (onLog != null) {
            onLog.accept(String.format("💥 Collision! Voiture #%d sur case [%d,%d] – HP: %d/%d",
                car.getId(), cell.getRow(), cell.getCol(), car.getHp(), car.getMaxHp()));
        }
        notifyUpdate();
    }

    /**
     * Appelé par une voiture lorsqu'elle est détruite (HP ≤ 0).
     */
    public void onCarDestroyed(Car car) {
        totalDestroyed.incrementAndGet();
        // Retirer des listes actives (sera aussi nettoyé lors du cleanup)
        activeCars.remove(car);
        carsVisitedGarage.remove(car.getId());
        // Recalculer l'état garage après destruction
        checkAllGarageVisited();
        if (onLog != null) {
            onLog.accept("💀 Voiture #" + car.getId() + " détruite!");
        }
        notifyUpdate();
    }

    /**
     * Appelé par une voiture lors de son passage au garage.
     * Vérifie si toutes les voitures actives sont passées au moins une fois.
     */
    public void onGarageVisit(Car car) {
        carsVisitedGarage.add(car.getId());
        if (onLog != null) {
            onLog.accept("🏠 Voiture #" + car.getId() + " est passée par le garage");
        }
        checkAllGarageVisited();
        notifyUpdate();
    }

    /**
     * Vérifie si toutes les voitures actives (non détruites) ont visité le garage.
     *
     * Synchronisation : accès concurrent possible depuis plusieurs threads voitures.
     * Le résultat est écrit dans volatile allVisitedGarage → visible immédiatement par l'UI.
     */
    private synchronized void checkAllGarageVisited() {
        List<Car> active = new ArrayList<>(activeCars);
        // Filtrer les voitures vivantes
        List<Car> alive = active.stream().filter(c -> !c.isDestroyed()).toList();
        if (alive.isEmpty()) {
            allVisitedGarage = false;
            return;
        }
        // Vérifier que chaque voiture vivante est dans l'ensemble des visiteurs
        allVisitedGarage = alive.stream().allMatch(c -> carsVisitedGarage.contains(c.getId()));
    }

    // =========================================================================
    // Pause / Reprise
    // =========================================================================

    /**
     * Met en pause tous les threads voitures.
     * Les threads appellent getPauseLock() + wait() dans leur boucle principale.
     */
    public void pause() {
        paused = true;
    }

    /**
     * Reprend tous les threads voitures en pause.
     * notifyAll() réveille tous les threads en attente sur pauseLock.
     */
    public void resume() {
        synchronized (pauseLock) {
            paused = false;
            pauseLock.notifyAll(); // réveil de tous les threads en attente
        }
    }

    /** Notifie l'interface graphique d'une mise à jour (thread-safe via SwingUtilities côté UI) */
    private void notifyUpdate() {
        if (onUpdate != null) onUpdate.accept(null);
    }

    // =========================================================================
    // Getters / Setters
    // =========================================================================

    public SimulationGrid getGrid() { return grid; }
    public List<Car> getActiveCars() { return Collections.unmodifiableList(activeCars); }
    public int getTotalCollisions() { return totalCollisions.get(); }
    public int getTotalDestroyed() { return totalDestroyed.get(); }
    public int getActiveCarCount() { return (int) activeCars.stream().filter(c -> !c.isDestroyed()).count(); }
    public boolean isAllVisitedGarage() { return allVisitedGarage; }
    public boolean isPaused() { return paused; }
    public boolean isRunning() { return running; }
    public Object getPauseLock() { return pauseLock; }
    public int getCarDelayMs() { return carDelayMs; }
    public int getMaxCollisionsBeforeDestroy() { return maxCollisionsBeforeDestroy; }

    public void setCarDelayMs(int ms) { this.carDelayMs = ms; }
    public void setMaxCollisionsBeforeDestroy(int n) { this.maxCollisionsBeforeDestroy = n; }
    public void setIntersectionCount(int n) { this.intersectionCount = n; }
    public void setUnprotectedCount(int n) { this.unprotectedCount = n; }
    public void setSemaphoreCapacity(int n) { this.semaphoreCapacity = n; }
    public void setOnUpdate(Consumer<Void> cb) { this.onUpdate = cb; }
    public void setOnLog(Consumer<String> cb) { this.onLog = cb; }
}
