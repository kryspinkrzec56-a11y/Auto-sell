package simba.autosell;

import baritone.api.BaritoneAPI;
import baritone.api.IBaritone;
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

/** Maszyna stanów: kopanie -> /sklep -> "Sprzedaj" -> shift+PPM na rudach -> kopanie. */
public class Seller {
    private enum State { OFF, MINING, WAIT_SHOP, WAIT_SELL_MENU, SELLING }

    private static final int TIMEOUT = 100; // 5 s

    private final Config config;
    private final Map<String, Integer> attempts = new HashMap<>();
    private State state = State.OFF;
    private int wait;
    private int timer;
    private int menuId;
    private String menuSnapshot;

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
            case WAIT_SHOP -> clickSellButton(mc, player);
            case WAIT_SELL_MENU -> waitForSellMenu(mc, player);
            case SELLING -> sellNext(mc, player);
            default -> { }
        }
    }

    private void checkInventory(Minecraft mc, LocalPlayer player) {
        if (mc.screen != null || freeSlots(player) > config.freeSlots) return;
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

    private void clickSellButton(Minecraft mc, LocalPlayer player) {
        if (!(mc.screen instanceof AbstractContainerScreen<?>)) {
            if (--timer <= 0) stop(mc, "Nie otworzyło się menu po /" + config.command + ".");
            return;
        }
        AbstractContainerMenu menu = player.containerMenu;
        String wanted = config.sellButton.toLowerCase(Locale.ROOT);
        Slot button = null;
        for (Slot slot : menu.slots) {
            if (slot.container instanceof Inventory || !slot.hasItem()) continue;
            String name = slot.getItem().getHoverName().getString().toLowerCase(Locale.ROOT);
            // przy kilku pasujących bierzemy ten najbardziej po prawej
            if (name.contains(wanted) && (button == null || slot.x > button.x)) button = slot;
        }
        if (button == null) {
            if (--timer <= 0) {
                printMenu(mc, menu);
                player.closeContainer();
                stop(mc, "Nie widzę przycisku \"" + config.sellButton + "\".");
            }
            return;
        }
        menuId = menu.containerId;
        menuSnapshot = snapshot(menu);
        mc.gameMode.handleInventoryMouseClick(menu.containerId, button.index, 0, ClickType.PICKUP, player);
        state = State.WAIT_SELL_MENU;
        timer = TIMEOUT;
        wait = config.delay;
    }

    /** Nie klikamy w rudy, dopóki menu naprawdę nie zmieni się na menu sprzedaży. */
    private void waitForSellMenu(Minecraft mc, LocalPlayer player) {
        AbstractContainerMenu menu = player.containerMenu;
        boolean open = mc.screen instanceof AbstractContainerScreen<?>;
        if (open && (menu.containerId != menuId || !snapshot(menu).equals(menuSnapshot))) {
            menuId = menu.containerId;
            state = State.SELLING;
            wait = config.delay;
        } else if (--timer <= 0) {
            if (open) player.closeContainer();
            stop(mc, "Nie otworzyło się menu sprzedaży.");
        }
    }

    private void sellNext(Minecraft mc, LocalPlayer player) {
        AbstractContainerMenu menu = player.containerMenu;
        if (!(mc.screen instanceof AbstractContainerScreen<?>) || menu.containerId != menuId) {
            stop(mc, "Menu sprzedaży zostało zamknięte lub zmienione.");
            return;
        }
        for (Slot slot : menu.slots) {
            if (!(slot.container instanceof Inventory) || !slot.hasItem()) continue;
            String id = itemId(slot.getItem());
            if (!selected(id) || attempts.getOrDefault(id, 0) >= 3) continue;
            attempts.merge(id, 1, Integer::sum);
            // przycisk 1 + QUICK_MOVE = shift + prawy przycisk myszy
            mc.gameMode.handleInventoryMouseClick(menu.containerId, slot.index, 1, ClickType.QUICK_MOVE, player);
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

    private void mine() {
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

    private static String snapshot(AbstractContainerMenu menu) {
        StringBuilder sb = new StringBuilder();
        for (Slot slot : menu.slots) {
            if (slot.container instanceof Inventory) continue;
            sb.append(slot.getItem().getHoverName().getString()).append('|');
        }
        return sb.toString();
    }

    private static void printMenu(Minecraft mc, AbstractContainerMenu menu) {
        for (Slot slot : menu.slots) {
            if (slot.container instanceof Inventory || !slot.hasItem()) continue;
            say(mc, "slot " + slot.index + ": " + slot.getItem().getHoverName().getString());
        }
    }

    private static void say(Minecraft mc, String text) {
        if (mc.player != null) {
            mc.player.displayClientMessage(Component.literal("[AutoSell] " + text), false);
        }
    }
}
