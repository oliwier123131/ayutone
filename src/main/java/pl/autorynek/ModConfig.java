package pl.autorynek;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

public class ModConfig {
    public static class Target {
        public ItemFingerprint item;
        public int quantity = 1;
        public long minUnitPrice = 10_000;
        /** kupuj, gdy cena za 1 szt. jest nie większa; 0 = nie kupuj */
        public long maxBuyPrice = 0;
    }

    public List<Target> targets = new ArrayList<>();
    public String sellTemplate = "/wystaw {amount} {price}";
    public String marketCommand = "/rynek";
    public String marketTitle = "";
    /** true = wystawia po wpisanej cenie bez sprawdzania rynku */
    public boolean fixedPrice = false;
    public boolean buyMode = false;
    public int buyLimit = 1;
    public boolean shulkers = false;
    /** 0 = spokojny, 1 = szybki, 2 = turbo */
    public int speed = 1;

    public int delayMin() { return new int[]{20, 8, 4}[speed]; }
    public int delayMax() { return new int[]{40, 16, 8}[speed]; }
    public int pauseSeconds() { return new int[]{120, 30, 10}[speed]; }

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    private static Path path() {
        return FabricLoader.getInstance().getConfigDir().resolve("autorynek.json");
    }

    public static ModConfig load() {
        try {
            if (Files.exists(path())) {
                ModConfig c = GSON.fromJson(Files.readString(path(), StandardCharsets.UTF_8), ModConfig.class);
                if (c != null) {
                    c.sanitize();
                    return c;
                }
            }
        } catch (IOException | RuntimeException e) {
            System.err.println("[AutoRynek] Błąd odczytu konfiguracji: " + e.getMessage());
        }
        return new ModConfig();
    }

    public void sanitize() {
        if (targets == null) targets = new ArrayList<>();
        targets.removeIf(t -> t == null || t.item == null);
        for (Target t : targets) {
            t.quantity = Math.max(1, Math.min(99, t.quantity));
            t.minUnitPrice = Math.max(1, Math.min(1_000_000_000_000L, t.minUnitPrice));
        }
        speed = Math.max(0, Math.min(2, speed));
    }

    public void save() {
        sanitize();
        try {
            Files.writeString(path(), GSON.toJson(this), StandardCharsets.UTF_8);
        } catch (IOException e) {
            System.err.println("[AutoRynek] Błąd zapisu konfiguracji: " + e.getMessage());
        }
    }
}
