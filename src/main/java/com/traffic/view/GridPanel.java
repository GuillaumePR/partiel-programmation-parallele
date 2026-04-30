package com.traffic.view;

import com.traffic.model.*;
import com.traffic.controller.SimulationController;

import javax.swing.*;
import java.awt.*;
import java.util.List;

/**
 * Panneau de rendu de la grille.
 * paintComponent() est appelé sur l'EDT (Event Dispatch Thread) de Swing.
 * Les données lues proviennent de threads voitures : utilisation de volatile
 * et de collections thread-safe pour éviter les incohérences visuelles.
 */
public class GridPanel extends JPanel {

    private static final int CELL_SIZE = 58;
    private static final int CAR_SIZE = 14;
    private static final int PADDING = 4;

    // Couleurs des types de cases
    private static final Color COLOR_NORMAL       = new Color(245, 245, 240);
    private static final Color COLOR_INTERSECTION = new Color(180, 180, 190); // gris
    private static final Color COLOR_UNPROTECTED  = new Color(255, 200, 210); // rose
    private static final Color COLOR_GARAGE       = new Color(160, 210, 255); // bleu
    private static final Color COLOR_GRID_LINE    = new Color(200, 200, 200);
    private static final Color COLOR_LOCK_ICON    = new Color(60, 60, 120);
    private static final Color COLOR_SEM_ICON     = new Color(80, 80, 80);
    private static final Color COLOR_COLLISION    = new Color(255, 80, 0, 180);

    private final SimulationController controller;

    public GridPanel(SimulationController controller) {
        this.controller = controller;
        setBackground(new Color(240, 240, 245));
    }

    @Override
    public Dimension getPreferredSize() {
        if (controller.getGrid() == null) return new Dimension(600, 600);
        return new Dimension(
            controller.getGrid().getCols() * CELL_SIZE + PADDING * 2,
            controller.getGrid().getRows() * CELL_SIZE + PADDING * 2
        );
    }

    @Override
    protected void paintComponent(Graphics g) {
        super.paintComponent(g);
        SimulationGrid grid = controller.getGrid();
        if (grid == null) {
            drawPlaceholder(g);
            return;
        }

        Graphics2D g2 = (Graphics2D) g;
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);

        // Dessin des cases
        for (int r = 0; r < grid.getRows(); r++) {
            for (int c = 0; c < grid.getCols(); c++) {
                drawCell(g2, grid.getCell(r, c), r, c);
            }
        }

        // Dessin des voitures par-dessus les cases
        List<Car> cars = controller.getActiveCars();
        // Copie locale pour éviter ConcurrentModificationException pendant le rendu
        Car[] carArray = cars.toArray(new Car[0]);
        for (Car car : carArray) {
            if (!car.isDestroyed()) {
                drawCar(g2, car);
            }
        }
    }

    /** Dessine une case avec sa couleur et ses icônes selon le type. */
    private void drawCell(Graphics2D g2, GridCell cell, int row, int col) {
        int x = PADDING + col * CELL_SIZE;
        int y = PADDING + row * CELL_SIZE;
        int w = CELL_SIZE - 1;
        int h = CELL_SIZE - 1;

        // Fond coloré selon le type
        Color bg = switch (cell.getType()) {
            case INTERSECTION -> COLOR_INTERSECTION;
            case UNPROTECTED  -> COLOR_UNPROTECTED;
            case GARAGE       -> COLOR_GARAGE;
            default           -> COLOR_NORMAL;
        };

        // Mise en évidence si la case est occupée
        int occ = cell.getOccupantCount();
        if (occ > 1 && cell.getType() == CellType.UNPROTECTED) {
            // Collision en cours : flash rouge
            bg = COLOR_COLLISION;
        } else if (occ > 0) {
            bg = bg.darker();
        }

        // Arrondi léger pour les cases
        g2.setColor(bg);
        g2.fillRoundRect(x + 1, y + 1, w - 1, h - 1, 8, 8);

        // Bordure
        g2.setColor(COLOR_GRID_LINE);
        g2.setStroke(new BasicStroke(1f));
        g2.drawRoundRect(x + 1, y + 1, w - 1, h - 1, 8, 8);

        // Icône et étiquette selon le type
        g2.setFont(new Font("SansSerif", Font.PLAIN, 9));
        switch (cell.getType()) {
            case INTERSECTION -> {
                g2.setColor(COLOR_SEM_ICON);
                g2.drawString("SEM", x + 3, y + 12);
                drawSemaphoreIcon(g2, x + w - 16, y + 3);
            }
            case UNPROTECTED -> {
                g2.setColor(new Color(200, 50, 50));
                g2.drawString("⚠", x + 3, y + 12);
            }
            case GARAGE -> {
                g2.setColor(new Color(20, 60, 150));
                g2.setFont(new Font("SansSerif", Font.BOLD, 10));
                g2.drawString("GARAGE", x + 3, y + 12);
            }
            case NORMAL -> {
                g2.setColor(COLOR_LOCK_ICON);
                g2.setFont(new Font("SansSerif", Font.PLAIN, 8));
                g2.drawString("🔒", x + 2, y + 11);
            }
        }

        // Coordonnées de la case (debug aid)
        g2.setColor(new Color(150, 150, 150, 120));
        g2.setFont(new Font("SansSerif", Font.PLAIN, 7));
        g2.drawString(row + "," + col, x + w - 20, y + h - 2);
    }

    /** Dessine une icône de sémaphore (3 ronds colorés) */
    private void drawSemaphoreIcon(Graphics2D g2, int x, int y) {
        Color[] lights = {Color.RED, Color.ORANGE, Color.GREEN};
        for (int i = 0; i < 3; i++) {
            g2.setColor(lights[i]);
            g2.fillOval(x, y + i * 5, 5, 4);
        }
    }

    /** Dessine une voiture (cercle coloré avec son ID et ses HP). */
    private void drawCar(Graphics2D g2, Car car) {
        // Lecture des positions volatile (visibilité garantie)
        int r = car.getRow();
        int c = car.getCol();

        int cx = PADDING + c * CELL_SIZE + CELL_SIZE / 2;
        int cy = PADDING + r * CELL_SIZE + CELL_SIZE / 2;

        // Corps de la voiture
        Color carColor = car.getColor();
        g2.setColor(carColor);
        g2.fillOval(cx - CAR_SIZE / 2, cy - CAR_SIZE / 2, CAR_SIZE, CAR_SIZE);

        // Contour blanc pour lisibilité
        g2.setColor(Color.WHITE);
        g2.setStroke(new BasicStroke(1.5f));
        g2.drawOval(cx - CAR_SIZE / 2, cy - CAR_SIZE / 2, CAR_SIZE, CAR_SIZE);

        // ID de la voiture
        g2.setColor(Color.WHITE);
        g2.setFont(new Font("SansSerif", Font.BOLD, 8));
        String label = String.valueOf(car.getId());
        FontMetrics fm = g2.getFontMetrics();
        g2.drawString(label, cx - fm.stringWidth(label) / 2, cy + fm.getAscent() / 2 - 1);

        // Barre de vie
        int barW = CAR_SIZE + 4;
        int barH = 3;
        int barX = cx - barW / 2;
        int barY = cy + CAR_SIZE / 2 + 2;
        double ratio = (double) car.getHp() / car.getMaxHp();
        Color hpColor = ratio > 0.6 ? new Color(50, 200, 50)
                      : ratio > 0.3 ? new Color(220, 180, 0)
                      : new Color(220, 50, 50);
        g2.setColor(new Color(50, 50, 50, 150));
        g2.fillRect(barX, barY, barW, barH);
        g2.setColor(hpColor);
        g2.fillRect(barX, barY, (int)(barW * ratio), barH);
    }

    private void drawPlaceholder(Graphics g) {
        g.setColor(new Color(180, 180, 190));
        g.setFont(new Font("SansSerif", Font.ITALIC, 16));
        g.drawString("Cliquez sur Démarrer pour lancer la simulation", 30, getHeight() / 2);
    }
}
