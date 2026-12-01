package pl.lobbyparkour;

import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.io.File;
import java.io.IOException;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

/**
 * Zapisuje ekwipunek gracza NA DYSK na czas biegu. Dzieki temu nawet po crashu
 * serwera gracz odzyska swoje przedmioty przy wejsciu.
 */
public final class InventoryStore {
    private final File dir;

    public InventoryStore(ParkourPlugin plugin) {
        this.dir = new File(plugin.getDataFolder(), "saved-inventories");
        //noinspection ResultOfMethodCallIgnored
        dir.mkdirs();
    }

    private File file(UUID id) {
        return new File(dir, id + ".yml");
    }

    public boolean has(UUID id) {
        return file(id).exists();
    }

    public void save(Player p) throws IOException {
        YamlConfiguration y = new YamlConfiguration();
        y.set("contents", Arrays.asList(p.getInventory().getContents()));
        y.save(file(p.getUniqueId()));
    }

    public boolean restore(Player p) {
        File f = file(p.getUniqueId());
        if (!f.exists()) return false;
        YamlConfiguration y = YamlConfiguration.loadConfiguration(f);
        List<?> raw = y.getList("contents");
        ItemStack[] contents = new ItemStack[p.getInventory().getContents().length];
        if (raw != null) {
            for (int i = 0; i < Math.min(raw.size(), contents.length); i++) {
                if (raw.get(i) instanceof ItemStack s) contents[i] = s;
            }
        }
        p.getInventory().clear();
        p.getInventory().setContents(contents);
        //noinspection ResultOfMethodCallIgnored
        f.delete();
        return true;
    }
}
