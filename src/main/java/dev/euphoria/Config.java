package dev.euphoria;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;
import net.fabricmc.loader.api.FabricLoader;

/** Настройки в config/pb_euphoria.properties. */
public final class Config {
    /** Во сколько раз ослаблен урон оружия Point Blank по мобам (1 — без изменений). */
    public static float damageMultiplier = 0.5f;
    /** Сколько здоровья в секунду отнимает кровотечение из артерии. */
    public static float bleedPerSecond = 1.0f;
    public static int bleedSeconds = 12;
    /** Шанс задеть артерию при попадании не в опасную зону. */
    public static float arteryChance = 0.06f;

    public static void load() {
        Path file = FabricLoader.getInstance().getConfigDir().resolve("pb_euphoria.properties");
        Properties p = new Properties();
        try {
            if (Files.exists(file)) {
                try (Reader in = Files.newBufferedReader(file)) { p.load(in); }
            } else {
                p.setProperty("damageMultiplier", String.valueOf(damageMultiplier));
                p.setProperty("bleedPerSecond", String.valueOf(bleedPerSecond));
                p.setProperty("bleedSeconds", String.valueOf(bleedSeconds));
                p.setProperty("arteryChance", String.valueOf(arteryChance));
                try (Writer out = Files.newBufferedWriter(file)) {
                    p.store(out, "damageMultiplier: урон оружия Point Blank по мобам (0.5 = вдвое меньше)\n"
                            + "bleedPerSecond/bleedSeconds: кровотечение из артерии; arteryChance: случайный шанс задеть артерию");
                }
            }
            damageMultiplier = Math.max(0.01f, Float.parseFloat(p.getProperty("damageMultiplier", "0.5")));
            bleedPerSecond = Math.max(0, Float.parseFloat(p.getProperty("bleedPerSecond", "1.0")));
            bleedSeconds = Math.max(0, Integer.parseInt(p.getProperty("bleedSeconds", "12")));
            arteryChance = Math.max(0, Float.parseFloat(p.getProperty("arteryChance", "0.06")));
        } catch (IOException | NumberFormatException e) {
            System.err.println("[pb_euphoria] не удалось прочитать настройки, использую стандартные: " + e);
        }
    }
}
