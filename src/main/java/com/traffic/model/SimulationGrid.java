package com.traffic.model;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

/**
 * Grille 2D de la simulation.
 * Gère la disposition des cases et leur type (NORMAL, INTERSECTION, UNPROTECTED, GARAGE).
 */
public class SimulationGrid {

    private final int rows;
    private final int cols;
    private final GridCell[][] cells;
    private int garageRow;
    private int garageCol;

    /**
     * Construit la grille avec la répartition de types spécifiée.
     *
     * @param rows             nombre de lignes
     * @param cols             nombre de colonnes
     * @param intersectionCount nombre de carrefours (INTERSECTION)
     * @param unprotectedCount nombre de cases non protégées (UNPROTECTED)
     * @param semCapacity      capacité des sémaphores pour les intersections
     */
    public SimulationGrid(int rows, int cols, int intersectionCount, int unprotectedCount, int semCapacity) {
        this.rows = rows;
        this.cols = cols;
        this.cells = new GridCell[rows][cols];
        buildGrid(intersectionCount, unprotectedCount, semCapacity);
    }

    /**
     * Construit la grille en assignant aléatoirement les types de cases.
     * Le garage est placé en bas à droite. Les intersections et zones non protégées
     * sont réparties aléatoirement sur les cases restantes.
     */
    private void buildGrid(int intersectionCount, int unprotectedCount, int semCapacity) {
        // Le garage est fixé en bas à droite de la grille
        garageRow = rows - 1;
        garageCol = cols - 1;

        // Créer une liste de toutes les positions sauf le garage
        List<int[]> positions = new ArrayList<>();
        for (int r = 0; r < rows; r++) {
            for (int c = 0; c < cols; c++) {
                if (r != garageRow || c != garageCol) {
                    positions.add(new int[]{r, c});
                }
            }
        }

        // Mélange aléatoire pour une distribution équitable
        Collections.shuffle(positions, new Random());

        // Placer le garage
        cells[garageRow][garageCol] = new GridCell(garageRow, garageCol, CellType.GARAGE, 1);

        int idx = 0;

        // Placer les intersections (protégées par Semaphore)
        int intersections = Math.min(intersectionCount, positions.size() - 1);
        for (int i = 0; i < intersections && idx < positions.size(); i++, idx++) {
            int[] pos = positions.get(idx);
            cells[pos[0]][pos[1]] = new GridCell(pos[0], pos[1], CellType.INTERSECTION, semCapacity);
        }

        // Placer les zones non protégées
        int unprotected = Math.min(unprotectedCount, positions.size() - intersections - 1);
        for (int i = 0; i < unprotected && idx < positions.size(); i++, idx++) {
            int[] pos = positions.get(idx);
            cells[pos[0]][pos[1]] = new GridCell(pos[0], pos[1], CellType.UNPROTECTED, 1);
        }

        // Toutes les cases restantes sont NORMAL (protégées par ReentrantLock)
        for (; idx < positions.size(); idx++) {
            int[] pos = positions.get(idx);
            cells[pos[0]][pos[1]] = new GridCell(pos[0], pos[1], CellType.NORMAL, 1);
        }
    }

    public GridCell getCell(int row, int col) {
        return cells[row][col];
    }

    public int getRows() { return rows; }
    public int getCols() { return cols; }
    public int getGarageRow() { return garageRow; }
    public int getGarageCol() { return garageCol; }
}
