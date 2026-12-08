package simba.autosell;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.EnumSet;
import java.util.Set;

public class Config {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("autosell.json");

    public Set<Ore> ores = EnumSet.noneOf(Ore.class);
    public String command = "sklep";
    /** Opóźnienie między kliknięciami w tickach (20 ticków = 1 s). */
    public int delay = 10;
    /** Sprzedawaj, gdy wolnych slotów jest tyle lub mniej. */
    public int freeSlots = 0;
    /** Tryb tunelu (legitMine w Baritone): kopie tunele i bierze rudy, które się odsłonią. */
    public boolean tunnel = false;
    public int tunnelY = -59;
    /** Wyrzucaj bruk, ziemię itp., gdy w ekwipunku robi się ciasno. */
    public boolean dropJunk = true;

    public static Config load() {
        try {
            if (Files.exists(FILE)) {
                Config c = GSON.fromJson(Files.readString(FILE), Config.class);
                if (c != null) {
                    if (c.ores == null) c.ores = EnumSet.noneOf(Ore.class);
                    c.ores.remove(null);
                    if (c.command == null) c.command = "sklep";
                    return c;
                }
            }
        } catch (Exception e) {
            System.err.println("[AutoSell] Nie mogę wczytać configu: " + e);
        }
        return new Config();
    }

    public void save() {
        try {
            Files.writeString(FILE, GSON.toJson(this));
        } catch (IOException e) {
            System.err.println("[AutoSell] Nie mogę zapisać configu: " + e);
        }
    }
}
