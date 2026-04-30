package com.traffic.model;

/**
 * Types de cases de la grille.
 * Chaque type détermine le mécanisme de synchronisation utilisé.
 */
public enum CellType {
    /**
     * Case normale protégée par un ReentrantLock (mutex).
     * Une seule voiture peut l'occuper à la fois.
     */
    NORMAL,

    /**
     * Carrefour protégé par un Semaphore.
     * Plusieurs voitures peuvent l'occuper simultanément (selon le nombre de permits).
     * Apparaît en gris dans l'interface.
     */
    INTERSECTION,

    /**
     * Zone non protégée – aucun mécanisme de synchronisation.
     * Les voitures peuvent se trouver simultanément sur la même case,
     * provoquant des collisions et des dégâts.
     * Apparaît en rose dans l'interface.
     */
    UNPROTECTED,

    /**
     * Garage – case spéciale.
     * Protégée par un mutex. Lorsque toutes les voitures actives y sont passées
     * au moins une fois, un indicateur visuel est activé.
     * Apparaît en bleu dans l'interface.
     */
    GARAGE
}
