package com.traffic;

import com.traffic.controller.SimulationController;
import com.traffic.view.MainFrame;

import javax.swing.*;

/**
 * Point d'entrée de l'application.
 *
 * La fenêtre Swing est créée sur l'Event Dispatch Thread (EDT) via
 * SwingUtilities.invokeLater(), conformément aux bonnes pratiques Swing
 * pour éviter les problèmes de thread-safety de l'interface graphique.
 */
public class Main {

    public static void main(String[] args) {
        // Configuration du Look and Feel système pour un rendu natif
        try {
            UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
        } catch (Exception ignored) {}

        // Création du contrôleur (peut être créé hors EDT car pas encore lié à l'UI)
        SimulationController controller = new SimulationController();

        // Lancement de l'interface sur l'EDT
        SwingUtilities.invokeLater(() -> {
            MainFrame frame = new MainFrame(controller);
            frame.setVisible(true);
        });
    }
}
