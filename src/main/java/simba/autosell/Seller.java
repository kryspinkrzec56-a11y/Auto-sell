package simba.autosell;

import baritone.api.BaritoneAPI;
import baritone.api.IBaritone;
import baritone.api.Settings;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** Maszyna stanów: kopanie -> /sklep -> kompas -> czerwona wełna -> shift+PPM na ikonie rudy w sklepie -> kopanie. */
public class Seller {
    private enum State { OFF, MINING, WAIT_SHOP, WAIT_CATEGORY, WAIT_SELL_MENU, SELLING }

    private static final int TIMEOUT = 100; // 5 s
    /** Tylko te przedmioty mogą zostać wyrzucone. */
    private static final Set<String> JUNK = Set.of(
            "cobblestone", "cobbled_deepslate", "stone", "deepslate", "dirt", "gravel", "andesite", "diorite",
            "granite", "tuff", "calcite", "dripstone_block", "flint", "netherrack", "basalt", "smooth_basalt",
            "blackstone");
    /** Jeden stack z tych zostaje, żeby Baritone miał z czego stawiać bloki. */
    private static final Set<String> BUILDING = Set.of(
            "cobblestone", "cobbled_deepslate", "stone", "dirt", "netherrack");

    private final Config config;
    private final Map<String, Integer> attempts = new HashMap<>();
    private State state = State.OFF;
    private int wait;
    private int timer;

    public Seller(Config config) {
        this.config = config;
    }

    public boolean running() {
        return state != State.OFF;
    }

    public void start(Minecraft mc) {
        if (mc.player == null) return;
        if (config.ores.isEmpty()) {
            say(mc, "Zaznacz najpierw przynajmniej jedną rudę.");
            return;
        }
        mine();
        state = State.MINING;
        wait = 20;
        say(mc, "Start.");
    }

    public void stop(Minecraft mc, String reason) {
        if (state == State.OFF) return;
        state = State.OFF;
        baritone().getPathingBehavior().cancelEverything();
        say(mc, reason);
    }

    public void tick(Minecraft mc) {
        if (state == State.OFF) return;
        LocalPlayer player = mc.player;
        if (player == null || mc.gameMode == null) {
            state = State.OFF;
            baritone().getPathingBehavior().cancelEverything();
            return;
        }
        if (wait > 0) {
            wait--;
            return;
        }
        switch (state) {
            case MINING -> checkInventory(mc, player);
            case WAIT_SHOP -> clickButton(mc, player, "compass", State.WAIT_CATEGORY);
            case WAIT_CATEGORY -> clickButton(mc, player, "red_wool", State.WAIT_SELL_MENU);
            case WAIT_SELL_MENU -> waitForSellMenu(mc, player);
            case SELLING -> sellNext(mc, player);
            default -> { }
        }
    }

    private void checkInventory(Minecraft mc, LocalPlayer player) {
        if (mc.screen != null) return;
        // najpierw śmieci (po jednym stacku), dopiero potem ewentualna sprzedaż
        if (config.dropJunk && freeSlots(player) <= 9 && dropJunk(mc, player)) {
            wait = config.delay;
            return;
        }
        if (freeSlots(player) > config.freeSlots) return;
        if (!hasOre(player)) {
            stop(mc, "Ekwipunek pełny, ale nie ma w nim zaznaczonych rud. Zatrzymuję.");
            return;
        }
        baritone().getPathingBehavior().cancelEverything();
        attempts.clear();
        player.connection.sendCommand(config.command);
        state = State.WAIT_SHOP;
        timer = TIMEOUT;
        wait = config.delay;
    }

    /** Czeka na przycisk (po ID przedmiotu) w menu sklepu i klika go lewym. */
    private void clickButton(Minecraft mc, LocalPlayer player, String buttonId, State next) {
        AbstractContainerMenu menu = player.containerMenu;
        Slot button = shopOpen(mc) ? find(menu, buttonId) : null;
        if (button == null) {
            if (--timer <= 0) fail(mc, player, "Nie widzę w sklepie przycisku " + buttonId + ".");
            return;
        }
        mc.gameMode.handleInventoryMouseClick(menu.containerId, button.index, 0, ClickType.PICKUP, player);
        state = next;
        timer = TIMEOUT;
        wait = config.delay;
    }

    /** Nie klikamy w rudy, dopóki nie otworzy się lista przedmiotów do sprzedaży. */
    private void waitForSellMenu(Minecraft mc, LocalPlayer player) {
        if (shopOpen(mc) && sellMenu(player.containerMenu)) {
            state = State.SELLING;
            timer = TIMEOUT;
            wait = config.delay;
        } else if (--timer <= 0) {
            fail(mc, player, "Nie otworzyło się menu sprzedaży.");
        }
    }

    private void sellNext(Minecraft mc, LocalPlayer player) {
        // serwer może otwierać menu od nowa po każdej sprzedaży, więc chwilę czekamy
        AbstractContainerMenu menu = player.containerMenu;
        if (!shopOpen(mc) || !sellMenu(menu)) {
            if (--timer <= 0) fail(mc, player, "Menu sprzedaży zostało zamknięte.");
            return;
        }
        timer = TIMEOUT;
        for (Slot slot : menu.slots) {
            if (!(slot.container instanceof Inventory) || !slot.hasItem()) continue;
            String id = itemId(slot.getItem());
            if (!selected(id) || attempts.getOrDefault(id, 0) >= 3) continue;
            // celujemy w ikonę tej samej rudy w sklepie (u góry), nie w slot w ekwipunku
            Slot offer = find(menu, id);
            if (offer == null) {
                say(mc, "W sklepie nie ma: " + id + ", pomijam.");
                attempts.put(id, 3);
                continue;
            }
            attempts.merge(id, 1, Integer::sum);
            // przycisk 1 + QUICK_MOVE = shift + prawy przycisk myszy
            mc.gameMode.handleInventoryMouseClick(menu.containerId, offer.index, 1, ClickType.QUICK_MOVE, player);
            wait = config.delay;
            return;
        }
        player.closeContainer();
        if (freeSlots(player) <= config.freeSlots) {
            stop(mc, "Po sprzedaży ekwipunek dalej jest pełny. Zatrzymuję.");
            return;
        }
        mine();
        state = State.MINING;
        wait = 20;
    }

    private boolean dropJunk(Minecraft mc, LocalPlayer player) {
        if (player.containerMenu != player.inventoryMenu) return false;
        boolean kept = false;
        for (int i = 0; i < 36; i++) { // 0-8 to pasek, więc zapasowy stack zostaje najchętniej tam
            ItemStack stack = player.getInventory().getItem(i);
            if (stack.isEmpty()) continue;
            String id = itemId(stack);
            // przedmiotów z własną nazwą, opisem itp. nie ruszamy
            if (!JUNK.contains(id) || !stack.getComponentsPatch().isEmpty()) continue;
            if (!kept && BUILDING.contains(id)) {
                kept = true;
                continue;
            }
            int menuSlot = i < 9 ? 36 + i : i;
            // przycisk 1 + THROW = Ctrl+Q, wyrzuca cały stack
            mc.gameMode.handleInventoryMouseClick(player.inventoryMenu.containerId, menuSlot, 1, ClickType.THROW, player);
            return true;
        }
        return false;
    }

    private void mine() {
        Settings settings = BaritoneAPI.getSettings();
        // zbieraj to, co wypadło, i poczekaj chwilę na drop po wykopaniu
        settings.mineScanDroppedItems.value = true;
        settings.mineDropLoiterDurationMSThanksLouca.value = 1500L;
        settings.legitMine.value = config.tunnel;
        settings.legitMineYLevel.value = config.tunnelY;
        String[] blocks = config.ores.stream().flatMap(o -> o.blocks.stream()).toArray(String[]::new);
        baritone().getMineProcess().mineByName(blocks);
    }

    private static IBaritone baritone() {
        return BaritoneAPI.getProvider().getPrimaryBaritone();
    }

    private boolean selected(String itemId) {
        return config.ores.stream().anyMatch(o -> o.sells(itemId));
    }

    private boolean hasOre(LocalPlayer player) {
        for (int i = 0; i < 36; i++) {
            ItemStack stack = player.getInventory().getItem(i);
            if (!stack.isEmpty() && selected(itemId(stack))) return true;
        }
        return false;
    }

    private static int freeSlots(LocalPlayer player) {
        int free = 0;
        for (int i = 0; i < 36; i++) {
            if (player.getInventory().getItem(i).isEmpty()) free++;
        }
        return free;
    }

    private static String itemId(ItemStack stack) {
        return BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath();
    }

    private static boolean shopOpen(Minecraft mc) {
        return mc.screen instanceof AbstractContainerScreen<?>
                && mc.screen.getTitle().getString().toLowerCase(Locale.ROOT).contains("sklep");
    }

    /** Slot w górnej części menu (nie w ekwipunku) z danym przedmiotem. */
    private static Slot find(AbstractContainerMenu menu, String id) {
        for (Slot slot : menu.slots) {
            if (slot.container instanceof Inventory || !slot.hasItem()) continue;
            if (itemId(slot.getItem()).equals(id)) return slot;
        }
        return null;
    }

    private static boolean sellMenu(AbstractContainerMenu menu) {
        if (find(menu, "compass") != null || find(menu, "red_wool") != null) return false;
        long items = menu.slots.stream().filter(s -> !(s.container instanceof Inventory) && s.hasItem()).count();
        return items > 5;
    }

    private void fail(Minecraft mc, LocalPlayer player, String reason) {
        if (mc.screen instanceof AbstractContainerScreen<?>) {
            for (Slot slot : player.containerMenu.slots) {
                if (slot.container instanceof Inventory || !slot.hasItem()) continue;
                say(mc, "slot " + slot.index + ": " + itemId(slot.getItem()));
            }
            player.closeContainer();
        }
        stop(mc, reason);
    }

    private static void say(Minecraft mc, String text) {
        if (mc.player != null) {
            mc.player.displayClientMessage(Component.literal("[AutoSell] " + text), false);
        }
    }
}
