# Partiel progarmmation parallèle - Traffic simulator

## Démarrage

Le projet est en Java avec Maven
### Prérequis
- **JDK 17 ou supérieur** ([Adoptium Temurin](https://adoptium.net/) recommandé)
- Aucune dépendance externe (Swing inclus dans le JDK)

### Option A – Script fourni

**Linux / macOS :**
```bash
chmod +x build_and_run.sh
./build_and_run.sh
```

**Windows :**
```cmd
build_and_run.bat
```

### Option B – Compilation manuelle

```bash
# Depuis la racine du projet
find src -name "*.java" > sources.txt
mkdir -p out
javac --enable-preview --release 21 -d out @sources.txt

# Lancement direct
java --enable-preview -cp out com.traffic.Main
```

### Option C – Maven (si disponible)

```bash
mvn package
java --enable-preview -jar target/traffic-simulator.jar
```

### Dernier recours

Les autres méthodes n'ont pas réellement fonctionné chez moi, alors j'ai fait directement avec mon IDE IntelliJ :
- Ouvrir le projet avec IntelliJ
- Démarrer l'installation des dépendances via le panel Maven sur la droite
- Démarrer le projet en allant dans le fichier Main et sélectionner le fait de démarrer vie le fichier actuel, ou bien de cliquer sur l'icône de lancement près de la déclaration de la fonction main.

## Mécanismes de synchronisation

### 1. ReentrantLock (cases NORMAL et GARAGE)

```java
// GridCell.java – entrée sur une case normale
lock.lockInterruptibly();  // bloquant, réveillable par interruption
occupants.add(carId);

// ... la voiture traverse la case ...

if (lock.isHeldByCurrentThread()) lock.unlock();
```

ReentrantLock avec fairness à true plutot qu'un bloc synchronized pour éviter la famine avec une file d'attente.

---

### 2. Semaphore (cases INTERSECTION)

```java
// Initialisation dans GridCell
this.semaphore = new Semaphore(semCapacity, true);  // fair=true

// Entrée : acquire() bloque si tous les permits sont utilisés
semaphore.acquire();
occupants.add(carId);

// Sortie : release() restitue un permit
semaphore.release();
```
Le sémaphore ici permet de simuler un carrefour à capacité limitée, comme un feu de circulation en gros, avec un sémaphore à 1 permit se comporte comme un mutex 

---

### 3. AtomicInteger (compteurs globaux)

```java
// SimulationController.java
private final AtomicInteger totalCollisions = new AtomicInteger(0);
private final AtomicInteger totalDestroyed  = new AtomicInteger(0);

// Dans onCollision() appelé depuis n'importe quel thread voiture :
totalCollisions.incrementAndGet();  // opération CAS non-bloquante
```

Ici on a des AtomicInteger au lieu de synchronized pour les compteurs comme on pourrait s'y attendre, car ils ne sont pas bloquant.

---

### 4. Pause/Reprise via wait()/notifyAll()

```java
// Dans Car.run() – boucle principale
synchronized (controller.getPauseLock()) {
    while (controller.isPaused()) {
        controller.getPauseLock().wait();  // libère le verrou et attend
    }
}

// Dans SimulationController.resume()
synchronized (pauseLock) {
    paused = false;
    pauseLock.notifyAll();  // réveille tous les threads en attente
}
```

Ici pattern de producteur-consommateur avec wait et notifyAll

---

### 5. ExecutorService (gestion du pool de threads)

```java
// CachedThreadPool : crée des threads à la demande, les réutilise si disponibles
executor = Executors.newCachedThreadPool(r -> {
    Thread t = new Thread(r);
    t.setDaemon(true);  // threads démons : s'arrêtent avec la JVM
    return t;
});

// Arrêt propre
executor.shutdownNow();                   // envoie une InterruptedException à tous
executor.awaitTermination(2, TimeUnit.SECONDS);
```

utilisation du CachedThreadPool pour la création dynamique de voitures sans surcharge de création de threads.

---
