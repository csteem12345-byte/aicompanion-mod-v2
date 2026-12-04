package com.example.aicompanion.ai;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.fabricmc.loader.api.FabricLoader;

import java.nio.file.Files;
import java.nio.file.Path;

/** Настройки мода: файл config/aicompanion.json */
public class CompanionConfig {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("aicompanion.json");
    private static CompanionConfig instance = new CompanionConfig();

    public String apiKey = "";                      // ключ Gemini
    public String model = "gemini-flash-latest";    // модель
    public String companionName = "Крис";
    public String persona = "";                     // доп. описание характера, например: "саркастичный, любит шутить"
    public int thinkIntervalSeconds = 6;            // минимум секунд между запросами к Gemini
    public boolean infiniteBlocks = false;          // true = строит без расхода блоков (как в творчестве)
    public boolean allowDigging = true;             // может прокапывать туннели к цели
    public double reach = 4.4;                      // дальность рук в блоках
    public int teleportIfFarBlocks = 64;            // если игрок дальше — телепорт к нему (0 = выкл)
    public boolean debug = false;                   // показывать мысли персонажа в чате владельца

    public static CompanionConfig get() { return instance; }

    public static void load() {
        try {
            if (Files.exists(FILE)) {
                CompanionConfig c = GSON.fromJson(Files.readString(FILE), CompanionConfig.class);
                if (c != null) instance = c;
            }
            if ((instance.apiKey == null || instance.apiKey.isBlank()) && System.getenv("GEMINI_API_KEY") != null) {
                instance.apiKey = System.getenv("GEMINI_API_KEY");
            }
            save();
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    public static void save() {
        try { Files.writeString(FILE, GSON.toJson(instance)); } catch (Exception e) { e.printStackTrace(); }
    }
}
