package cz.nyoncode.stopar.app;

import cz.nyoncode.stopar.core.annotation.Nullable;
import cz.nyoncode.stopar.core.extract.Extractors;
import cz.nyoncode.stopar.core.settings.AppSettings;
import cz.nyoncode.stopar.core.util.CancellationToken;
import cz.nyoncode.stopar.ui.dialog.SplashWindow;
import cz.nyoncode.stopar.ui.log.LogReader;
import cz.nyoncode.stopar.ui.log.LogReaders;
import cz.nyoncode.stopar.ui.main.MainWindow;
import cz.nyoncode.stopar.ui.theme.Theme;

import javax.swing.JOptionPane;
import javax.swing.SwingUtilities;
import java.awt.Window;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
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
        // With anything to search for on the command line there is no window: a script, a scheduled task.
        if (CommandLine.wanted(args)) {
            System.setProperty("java.awt.headless", "true");
            System.exit(CommandLine.runOnConsole(args));
            return;
        }
        System.setProperty("awt.useSystemAAFontSettings", "on");
        System.setProperty("swing.aatext", "true");
        for (String arg : args) {
            if ("--software".equalsIgnoreCase(arg)) {
                // White windows on some remote desktops and virtual machines come from Direct3D.
                System.setProperty("sun.java2d.d3d", "false");
                System.setProperty("sun.java2d.noddraw", "true");
            }
        }

        List<String> logs = CommandLine.logFiles(args);
        if (!logs.isEmpty()) {
            SwingUtilities.invokeLater(() -> startLogReader(logs));
            return;
        }

        SwingUtilities.invokeLater(Main::start);
    }

    /** Only the log reader, on the files given; the program ends with its last window. */
    private static void startLogReader(List<String> files) {
        LogReader reader = LogReaders.get();
        if (reader == null) {
            System.err.println("Čtečka logů v této sestavě chybí (modul stopar-log).");
            System.exit(2);
            return;
        }
        AppSettings settings;
        try {
            settings = AppSettings.load();
        } catch (RuntimeException | LinkageError e) {
            settings = new AppSettings();
        }
        Theme.apply(Theme.Mode.fromSetting(settings.getTheme()));
        List<Path> paths = new ArrayList<>();
        for (String file : files) {
            paths.add(Paths.get(file).toAbsolutePath());
        }
        reader.openStandalone(paths);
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
