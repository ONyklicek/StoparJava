package cz.nyoncode.stopar.app;

import cz.nyoncode.stopar.core.annotation.Nullable;
import cz.nyoncode.stopar.core.extract.Extractors;
import cz.nyoncode.stopar.core.settings.AppSettings;
import cz.nyoncode.stopar.core.util.CancellationToken;
import cz.nyoncode.stopar.ui.dialog.SplashWindow;
import cz.nyoncode.stopar.ui.main.MainWindow;
import cz.nyoncode.stopar.ui.theme.Theme;

import javax.swing.JOptionPane;
import javax.swing.SwingUtilities;
import java.awt.Window;
import java.util.Locale;

/**
 * Starts Stopař: the splash with the real start-up steps, the settings, the theme, the window. Every
 * exception nothing else caught ends up in the window's list of problems rather than killing it.
 */
public final class Main {

    private Main() {
    }

    public static void main(String[] args) {
        // Czech everywhere the JDK formats something on its own (file choosers, option panes).
        Locale.setDefault(new Locale("cs", "CZ"));
        System.setProperty("awt.useSystemAAFontSettings", "on");
        System.setProperty("swing.aatext", "true");
        for (String arg : args) {
            if ("--software".equalsIgnoreCase(arg)) {
                // White windows on some remote desktops and virtual machines come from Direct3D.
                System.setProperty("sun.java2d.d3d", "false");
                System.setProperty("sun.java2d.noddraw", "true");
            }
        }

        SwingUtilities.invokeLater(Main::start);
    }

    private static void start() {
        SplashWindow splash = SplashWindow.open();
        // Compiling what the search runs starts with the splash and goes on while the query is typed.
        CancellationToken warmup = new CancellationToken();
        Warmup.start(warmup);
        Thread startup = new Thread(() -> {
            AppSettings settings;
            try {
                splash.step("Připravuji čtení dokumentů…", 20);
                Extractors.standard();
                pause();
                splash.step("Načítám nastavení…", 50);
                settings = AppSettings.load();
                settings.prepareSaving();
                pause();
            } catch (RuntimeException | LinkageError e) {
                settings = new AppSettings();
            }
            AppSettings loaded = settings;
            SwingUtilities.invokeLater(() -> {
                try {
                    splash.step("Připravuji vzhled…", 78);
                    Theme.apply(Theme.Mode.fromSetting(loaded.getTheme()));
                    splash.step("Otevírám okno…", 100);
                    MainWindow window = new MainWindow(loaded);
                    window.onSearchStarting(warmup::cancel);
                    installFailureHandler(window);
                    window.setVisible(true);
                    splash.close();
                } catch (RuntimeException | Error e) {
                    failStart(splash, e);
                }
            });
        }, "stopar-startup");
        startup.setDaemon(true);
        startup.start();
    }

    /**
     * The window could not be opened. The splash has no close button, so left on screen it would keep
     * the process running with nothing to end it but the task manager.
     */
    private static void failStart(SplashWindow splash, Throwable failure) {
        try {
            splash.close();
            Window owner = null;
            JOptionPane.showMessageDialog(owner, "Stopař se nepodařilo spustit: " + failure, "Stopař", JOptionPane.ERROR_MESSAGE);
        } finally {
            System.exit(1);
        }
    }

    /** A short pause so each step is seen; start-up is quick enough that the splash would only flicker. */
    private static void pause() {
        try {
            Thread.sleep(90);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private static void installFailureHandler(@Nullable MainWindow window) {
        Thread.setDefaultUncaughtExceptionHandler((thread, failure) -> SwingUtilities.invokeLater(() -> {
            if (window != null && window.isDisplayable()) {
                window.showFailure(failure);
            } else {
                Window owner = null;
                JOptionPane.showMessageDialog(owner, "Stopař narazil na chybu: " + failure, "Stopař", JOptionPane.ERROR_MESSAGE);
            }
        }));
    }
}
