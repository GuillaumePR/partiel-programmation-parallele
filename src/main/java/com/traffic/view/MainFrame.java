package com.traffic.view;

import com.traffic.controller.SimulationController;

import javax.swing.*;
import javax.swing.border.*;
import java.awt.*;
import java.awt.event.*;

/**
 * Fenêtre principale de l'application.
 *
 * L'interface Swing fonctionne sur l'Event Dispatch Thread (EDT).
 * Toutes les mises à jour de l'UI depuis les threads voitures doivent
 * passer par SwingUtilities.invokeLater() pour garantir la thread-safety de Swing.
 *
 * Un javax.swing.Timer est utilisé pour le rafraîchissement périodique de l'affichage
 * (toutes les 80ms) : ce timer s'exécute sur l'EDT, ce qui est sûr pour Swing.
 */
public class MainFrame extends JFrame {

    private final SimulationController controller;
    private GridPanel gridPanel;

    // Contrôles dynamiques
    private JSpinner spinnerCars;
    private JSpinner spinnerSpeed;
    private JSpinner spinnerIntersections;
    private JSpinner spinnerUnprotected;
    private JSpinner spinnerMaxCollisions;
    private JSpinner spinnerSemCapacity;

    // Indicateurs en temps réel
    private JLabel lblCollisions;
    private JLabel lblActive;
    private JLabel lblDestroyed;
    private JCheckBox chkGarage;

    // Journal d'événements
    private JTextArea logArea;

    // Boutons principaux
    private JButton btnStart;
    private JButton btnPause;
    private JButton btnStop;
    private JButton btnAddCar;

    // Timer de rafraîchissement de l'UI (javax.swing.Timer = EDT-safe)
    private Timer uiRefreshTimer;

    public MainFrame(SimulationController controller) {
        this.controller = controller;
        initUI();
        setupCallbacks();
    }

    private void initUI() {
        setTitle("🚗 Simulateur de Trafic – Synchronisation Concurrente");
        setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        setLayout(new BorderLayout(8, 8));
        getContentPane().setBackground(new Color(35, 35, 45));

        // Panneau grille (centre)
        gridPanel = new GridPanel(controller);
        JScrollPane gridScroll = new JScrollPane(gridPanel);
        gridScroll.setBorder(BorderFactory.createLineBorder(new Color(80, 80, 100), 2));
        gridScroll.setBackground(new Color(35, 35, 45));
        add(gridScroll, BorderLayout.CENTER);

        // Panneau de contrôle (droite)
        JPanel controlPanel = buildControlPanel();
        add(controlPanel, BorderLayout.EAST);

        // Journal d'événements (bas)
        JPanel logPanel = buildLogPanel();
        add(logPanel, BorderLayout.SOUTH);

        pack();
        setLocationRelativeTo(null);
        setResizable(true);

        // Timer de rafraîchissement : 80ms ≈ 12 fps
        // S'exécute sur l'EDT → pas de problème de thread-safety Swing
        uiRefreshTimer = new Timer(80, e -> {
            controller.cleanupDestroyedCars();
            updateIndicators();
            gridPanel.repaint();
        });
        uiRefreshTimer.start();
    }

    private JPanel buildControlPanel() {
        JPanel panel = new JPanel();
        panel.setLayout(new BoxLayout(panel, BoxLayout.Y_AXIS));
        panel.setBackground(new Color(40, 40, 55));
        panel.setBorder(new EmptyBorder(12, 12, 12, 12));
        panel.setPreferredSize(new Dimension(260, 0));

        panel.add(sectionTitle("⚙ Configuration"));
        panel.add(Box.createVerticalStrut(6));

        spinnerCars = addSpinner(panel, "Voitures initiales :", 5, 1, 30, 1);
        spinnerSpeed = addSpinner(panel, "Délai voiture (ms) :", 300, 50, 2000, 50);
        spinnerIntersections = addSpinner(panel, "Carrefours (SEM) :", 6, 0, 30, 1);
        spinnerUnprotected = addSpinner(panel, "Zones ⚠ (sans verrou) :", 8, 0, 30, 1);
        spinnerMaxCollisions = addSpinner(panel, "HP max (collisions) :", 3, 1, 20, 1);
        spinnerSemCapacity = addSpinner(panel, "Capacité sémaphore :", 2, 1, 5, 1);

        panel.add(Box.createVerticalStrut(10));
        panel.add(sectionTitle("▶ Contrôles"));
        panel.add(Box.createVerticalStrut(6));

        btnStart = styledButton("🚀 Démarrer", new Color(50, 160, 90));
        btnPause = styledButton("⏸ Pause", new Color(200, 150, 30));
        btnStop  = styledButton("⏹ Arrêter", new Color(180, 50, 50));
        btnAddCar = styledButton("➕ Ajouter voiture", new Color(50, 100, 200));

        btnPause.setEnabled(false);
        btnStop.setEnabled(false);
        btnAddCar.setEnabled(false);

        panel.add(btnStart);
        panel.add(Box.createVerticalStrut(4));
        panel.add(btnPause);
        panel.add(Box.createVerticalStrut(4));
        panel.add(btnStop);
        panel.add(Box.createVerticalStrut(4));
        panel.add(btnAddCar);
        panel.add(Box.createVerticalStrut(14));

        panel.add(sectionTitle("📊 Indicateurs"));
        panel.add(Box.createVerticalStrut(6));

        lblCollisions = indicatorLabel("Collisions : 0");
        lblActive     = indicatorLabel("Voitures actives : 0");
        lblDestroyed  = indicatorLabel("Détruites : 0");

        panel.add(lblCollisions);
        panel.add(lblActive);
        panel.add(lblDestroyed);
        panel.add(Box.createVerticalStrut(10));

        // Checkbox garage
        chkGarage = new JCheckBox("Toutes passées par le garage");
        chkGarage.setEnabled(false);
        chkGarage.setForeground(new Color(160, 220, 160));
        chkGarage.setBackground(new Color(40, 40, 55));
        chkGarage.setFont(new Font("SansSerif", Font.BOLD, 11));
        panel.add(chkGarage);

        panel.add(Box.createVerticalStrut(14));
        panel.add(buildLegend());

        return panel;
    }

    private JPanel buildLogPanel() {
        logArea = new JTextArea(6, 60);
        logArea.setEditable(false);
        logArea.setBackground(new Color(20, 20, 30));
        logArea.setForeground(new Color(200, 220, 200));
        logArea.setFont(new Font("Monospaced", Font.PLAIN, 11));
        logArea.setBorder(new EmptyBorder(4, 8, 4, 8));

        JScrollPane scroll = new JScrollPane(logArea);
        scroll.setBorder(BorderFactory.createLineBorder(new Color(80, 80, 100)));

        JPanel p = new JPanel(new BorderLayout());
        p.setBackground(new Color(20, 20, 30));
        p.setBorder(BorderFactory.createTitledBorder(
            BorderFactory.createLineBorder(new Color(80, 80, 100)),
            " Journal d'événements ",
            TitledBorder.LEFT, TitledBorder.TOP,
            new Font("SansSerif", Font.BOLD, 11),
            new Color(180, 180, 220)
        ));
        p.add(scroll, BorderLayout.CENTER);
        p.setPreferredSize(new Dimension(0, 140));
        return p;
    }

    private JPanel buildLegend() {
        JPanel p = new JPanel(new GridLayout(0, 1, 2, 2));
        p.setBackground(new Color(40, 40, 55));
        p.setBorder(BorderFactory.createTitledBorder(
            BorderFactory.createLineBorder(new Color(80, 80, 100)),
            " Légende ",
            TitledBorder.LEFT, TitledBorder.TOP,
            new Font("SansSerif", Font.BOLD, 10),
            new Color(180, 180, 220)
        ));

        addLegendItem(p, new Color(245, 245, 240), "Case normale (Mutex)");
        addLegendItem(p, new Color(180, 180, 190), "Intersection (Sémaphore)");
        addLegendItem(p, new Color(255, 200, 210), "Zone non protégée ⚠");
        addLegendItem(p, new Color(160, 210, 255), "Garage 🏠");
        return p;
    }

    private void addLegendItem(JPanel panel, Color color, String text) {
        JPanel row = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 1));
        row.setBackground(new Color(40, 40, 55));
        JLabel colorBox = new JLabel("  ");
        colorBox.setOpaque(true);
        colorBox.setBackground(color);
        colorBox.setBorder(BorderFactory.createLineBorder(Color.GRAY));
        colorBox.setPreferredSize(new Dimension(16, 12));
        JLabel lbl = new JLabel(text);
        lbl.setForeground(new Color(200, 200, 210));
        lbl.setFont(new Font("SansSerif", Font.PLAIN, 10));
        row.add(colorBox);
        row.add(lbl);
        panel.add(row);
    }

    // =========================================================================
    // Wiring des boutons
    // =========================================================================

    private void setupCallbacks() {
        // Callback de mise à jour depuis les threads voitures
        // SwingUtilities.invokeLater garantit que l'UI est mise à jour sur l'EDT
        controller.setOnUpdate(v -> SwingUtilities.invokeLater(this::updateIndicators));

        // Callback de log : ajout au JTextArea sur l'EDT
        controller.setOnLog(msg -> SwingUtilities.invokeLater(() -> appendLog(msg)));

        btnStart.addActionListener(e -> {
            // Lecture des paramètres depuis les spinners (sur l'EDT)
            controller.setCarDelayMs((int) spinnerSpeed.getValue());
            controller.setIntersectionCount((int) spinnerIntersections.getValue());
            controller.setUnprotectedCount((int) spinnerUnprotected.getValue());
            controller.setMaxCollisionsBeforeDestroy((int) spinnerMaxCollisions.getValue());
            controller.setSemaphoreCapacity((int) spinnerSemCapacity.getValue());
            controller.start((int) spinnerCars.getValue());

            btnStart.setEnabled(false);
            btnPause.setEnabled(true);
            btnStop.setEnabled(true);
            btnAddCar.setEnabled(true);
            gridPanel.revalidate();
        });

        btnPause.addActionListener(e -> {
            if (controller.isPaused()) {
                controller.resume();
                btnPause.setText("⏸ Pause");
            } else {
                controller.pause();
                btnPause.setText("▶ Reprendre");
            }
        });

        btnStop.addActionListener(e -> {
            controller.stop();
            btnStart.setEnabled(true);
            btnPause.setEnabled(false);
            btnStop.setEnabled(false);
            btnAddCar.setEnabled(false);
            btnPause.setText("⏸ Pause");
            appendLog("🛑 Simulation arrêtée.");
        });

        btnAddCar.addActionListener(e -> controller.spawnCar());

        // Mise à jour dynamique de la vitesse sans redémarrer
        spinnerSpeed.addChangeListener(e -> controller.setCarDelayMs((int) spinnerSpeed.getValue()));
    }

    // =========================================================================
    // Mise à jour de l'UI (appelée sur l'EDT)
    // =========================================================================

    private void updateIndicators() {
        lblCollisions.setText("💥 Collisions : " + controller.getTotalCollisions());
        lblActive.setText("🚗 Actives : " + controller.getActiveCarCount());
        lblDestroyed.setText("💀 Détruites : " + controller.getTotalDestroyed());
        // La checkbox se coche automatiquement lorsque toutes les voitures ont visité le garage
        chkGarage.setSelected(controller.isAllVisitedGarage());
    }

    private void appendLog(String msg) {
        logArea.append(msg + "\n");
        // Auto-scroll vers le bas
        logArea.setCaretPosition(logArea.getDocument().getLength());
        // Limiter le log à 500 lignes pour éviter la saturation mémoire
        String text = logArea.getText();
        String[] lines = text.split("\n");
        if (lines.length > 500) {
            StringBuilder sb = new StringBuilder();
            for (int i = lines.length - 400; i < lines.length; i++) {
                sb.append(lines[i]).append("\n");
            }
            logArea.setText(sb.toString());
        }
    }

    // =========================================================================
    // Helpers UI
    // =========================================================================

    private JSpinner addSpinner(JPanel parent, String label, int value, int min, int max, int step) {
        JPanel row = new JPanel(new BorderLayout(4, 0));
        row.setBackground(new Color(40, 40, 55));
        row.setMaximumSize(new Dimension(Integer.MAX_VALUE, 30));

        JLabel lbl = new JLabel(label);
        lbl.setForeground(new Color(190, 190, 210));
        lbl.setFont(new Font("SansSerif", Font.PLAIN, 11));

        JSpinner spinner = new JSpinner(new SpinnerNumberModel(value, min, max, step));
        spinner.setMaximumSize(new Dimension(70, 26));
        spinner.setPreferredSize(new Dimension(70, 26));

        row.add(lbl, BorderLayout.CENTER);
        row.add(spinner, BorderLayout.EAST);

        parent.add(row);
        parent.add(Box.createVerticalStrut(3));
        return spinner;
    }

    private JButton styledButton(String text, Color bg) {
        JButton btn = new JButton(text);
        btn.setBackground(bg);
        btn.setForeground(Color.WHITE);
        btn.setFont(new Font("SansSerif", Font.BOLD, 12));
        btn.setFocusPainted(false);
        btn.setBorderPainted(false);
        btn.setOpaque(true);
        btn.setAlignmentX(Component.CENTER_ALIGNMENT);
        btn.setMaximumSize(new Dimension(Integer.MAX_VALUE, 32));
        btn.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        return btn;
    }

    private JLabel sectionTitle(String text) {
        JLabel lbl = new JLabel(text);
        lbl.setForeground(new Color(160, 180, 255));
        lbl.setFont(new Font("SansSerif", Font.BOLD, 12));
        lbl.setAlignmentX(Component.LEFT_ALIGNMENT);
        return lbl;
    }

    private JLabel indicatorLabel(String text) {
        JLabel lbl = new JLabel(text);
        lbl.setForeground(new Color(220, 220, 240));
        lbl.setFont(new Font("SansSerif", Font.PLAIN, 12));
        return lbl;
    }
}
