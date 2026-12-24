package com.veylon;

public final class Main {

    public static void main(String[] args) {
        String version = Main.class.getPackage().getImplementationVersion();
        System.out.println("VEYLON: Deep Frontier "
                + (version == null ? "(development)" : "v" + version)
                + " - starting...");
        Game game = null;
        try {
            game = new Game();
            game.run();
        } catch (Throwable t) {
            t.printStackTrace();
            try {
                if (game != null) {
                    game.saves.playtest().crashed(t);
                }
            } finally {
                System.exit(1);
            }
        }
    }
}
