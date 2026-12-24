package com.veylon;

import com.veylon.gfx.GraphicsSettings;

import java.util.Locale;

/**
 * The {@code VEYLON_*} variables that replace a graphics setting for one session: resolution, UI
 * scale, VSync, fullscreen and shadows. They ship with the game, since the release smoke and timed
 * captures of a package need them. An invalid value is reported and ignored, and nothing here writes
 * the settings file.
 */
final class SettingsOverrides {

    private SettingsOverrides() {
    }

    /** Applied before the window is created, e.g. {@code VEYLON_RESOLUTION=1920x1080}. */
    static void apply(GraphicsSettings settings) {
        String configured = System.getenv("VEYLON_RESOLUTION");
        if (configured != null && !configured.isBlank()) {
            String[] parts = configured.trim().toLowerCase(Locale.ROOT).split("x");
            try {
                if (parts.length != 2) throw new NumberFormatException("expected WIDTHxHEIGHT");
                int width = Integer.parseInt(parts[0].trim());
                int height = Integer.parseInt(parts[1].trim());
                if (width < 960 || height < 540 || width > 7680 || height > 4320) {
                    throw new NumberFormatException("outside supported range");
                }
                settings.windowWidth = width;
                settings.windowHeight = height;
                settings.fullscreen = false;
                System.out.println("[settings] QA resolution override " + width + "x" + height);
            } catch (NumberFormatException e) {
                System.err.println("[settings] ignoring invalid VEYLON_RESOLUTION='" + configured + "'");
            }
        }
        String uiScale = System.getenv("VEYLON_UI_SCALE");
        if (uiScale != null && !uiScale.isBlank()) {
            try {
                settings.uiScale = Math.max(0.75f,
                        Math.min(1.5f, Float.parseFloat(uiScale.trim())));
                System.out.println("[settings] QA UI scale override " + settings.uiScale);
            } catch (NumberFormatException e) {
                System.err.println("[settings] ignoring invalid VEYLON_UI_SCALE='" + uiScale + "'");
            }
        }
        String vsync = System.getenv("VEYLON_VSYNC");
        if (vsync != null && !vsync.isBlank()) {
            settings.vsync = !(vsync.equals("0") || vsync.equalsIgnoreCase("false")
                    || vsync.equalsIgnoreCase("off"));
            System.out.println("[settings] QA VSync override " + settings.vsync);
        }
        String fullscreen = System.getenv("VEYLON_FULLSCREEN");
        if (fullscreen != null && !fullscreen.isBlank()) {
            settings.fullscreen = !(fullscreen.equals("0")
                    || fullscreen.equalsIgnoreCase("false")
                    || fullscreen.equalsIgnoreCase("off"));
            System.out.println("[settings] QA fullscreen override " + settings.fullscreen);
        }
        String shadows = System.getenv("VEYLON_SHADOWS");
        if (shadows != null && !shadows.isBlank()) {
            try {
                settings.shadowQuality = Math.max(0,
                        Math.min(2, Integer.parseInt(shadows.trim())));
                System.out.println("[settings] QA shadow override " + settings.shadowQuality);
            } catch (NumberFormatException e) {
                System.err.println("[settings] ignoring invalid VEYLON_SHADOWS='" + shadows + "'");
            }
        }
    }
}
