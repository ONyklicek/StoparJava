package cz.nyoncode.stopar.ui.theme;

import cz.nyoncode.stopar.core.annotation.Nullable;

import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import javax.swing.UnsupportedLookAndFeelException;
import java.awt.Window;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * The theme in force and switching it. "System" follows the operating system, which can flip while
 * the window is open, so it is watched and not only read at start.
 */
public final class Theme {

    /** What the three theme buttons choose between. */
    public enum Mode {
        LIGHT("Light"), DARK("Dark"), SYSTEM("System");

        private final String setting;

        Mode(String setting) {
            this.setting = setting;
        }

        /** The word the settings file uses. */
        public String setting() {
            return setting;
        }

        public static Mode fromSetting(@Nullable String value) {
            for (Mode mode : values()) {
                if (mode.setting.equalsIgnoreCase(value == null ? "" : value)) {
                    return mode;
                }
            }
            return SYSTEM;
        }
    }

    private static volatile Palette palette = Palette.LIGHT;
    private static volatile Mode mode = Mode.SYSTEM;
    private static final List<Runnable> LISTENERS = new CopyOnWriteArrayList<>();
    private static @Nullable Thread watcher;

    private Theme() {
    }

    /** The palette in force, so a component drawn in code can ask what it is on. */
    public static Palette palette() {
        return palette;
    }

    public static Mode mode() {
        return mode;
    }

    /** Called on the event thread after the palette changed and every window was restyled. */
    public static void onChange(Runnable listener) {
        LISTENERS.add(listener);
    }

    /** Installs the look for the mode. Call on the event thread; the first call may happen before any window exists. */
    public static void apply(Mode chosen) {
        mode = chosen;
        boolean dark = chosen == Mode.DARK || (chosen == Mode.SYSTEM && SystemTheme.isDark());
        install(Palette.of(dark));
        if (chosen == Mode.SYSTEM) {
            startWatching();
        }
    }

    private static void install(Palette next) {
        palette = next;
        try {
            UIManager.setLookAndFeel(new StoparLookAndFeel(next));
        } catch (UnsupportedLookAndFeelException e) {
            // Metal is always supported; nothing sensible to do otherwise
            return;
        }
        for (Window window : Window.getWindows()) {
            SwingUtilities.updateComponentTreeUI(window);
            window.repaint();
        }
        for (Runnable listener : LISTENERS) {
            listener.run();
        }
    }

    /** Polls the system setting while "System" is chosen; cheap, and there is no event to listen to. */
    private static synchronized void startWatching() {
        if (watcher != null) {
            return;
        }
        Thread thread = new Thread(() -> {
            boolean last = palette.dark;
            while (true) {
                try {
                    Thread.sleep(15000);
                } catch (InterruptedException e) {
                    return;
                }
                if (mode != Mode.SYSTEM) {
                    continue;
                }
                boolean now = SystemTheme.isDark();
                if (now != last) {
                    last = now;
                    SwingUtilities.invokeLater(() -> {
                        if (mode == Mode.SYSTEM && palette.dark != now) {
                            install(Palette.of(now));
                        }
                    });
                }
            }
        }, "stopar-theme-watch");
        thread.setDaemon(true);
        thread.start();
        watcher = thread;
    }
}
