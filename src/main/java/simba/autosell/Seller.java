package simba.autosell;

import baritone.api.BaritoneAPI;
import baritone.api.IBaritone;
import baritone.api.Settings;
import baritone.api.pathing.goals.GoalBlock;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** Maszyna stanów: kopanie -> /sklep -> kompas -> czerwona wełna -> shift+PPM na ikonie rudy w sklepie -> kopanie. */
public class Seller {
    private enum State { OFF, MINING, COLLECTING, STOPPING, WAIT_SHOP, WAIT_CATEGORY, WAIT_SELL_MENU, SELLING }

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
    private int rescan;
    private int tries;
    private boolean forceSell;
    private ItemEntity target;
    /** Przedmioty, do których nie udało się dojść. */
    private final Set<Integer> ignored = new HashSet<>();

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
        ignored.clear();
        forceSell = false;
        mine();
        state = State.MINING;
        wait = 20;
        say(mc, "Start.");
    }

    /** Przycisk "Sprzedaj teraz": sprzedaje bez czekania na pełny ekwipunek, potem kopie dalej. */
    public void sellNow(Minecraft mc) {
        if (!running()) start(mc);
        if (running()) forceSell = true;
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
            case MINING -> mineTick(mc, player);
            case COLLECTING -> collectTick(mc, player);
            case STOPPING -> {
                // piszemy komendę dopiero, gdy postać stoi na ziemi (najdłużej czekamy 5 s)
                if (player.onGround() || --timer <= 0) openShop(mc, player);
            }
            case WAIT_SHOP -> {
                if (!shopOpen(mc) && timer <= 1 && tries < 3) openShop(mc, player);
                else clickButton(mc, player, "compass", State.WAIT_CATEGORY);
            }
            case WAIT_CATEGORY -> clickButton(mc, player, "red_wool", State.WAIT_SELL_MENU);
            case WAIT_SELL_MENU -> waitForSellMenu(mc, player);
            case SELLING -> sellNext(mc, player);
            default -> { }
        }
    }

    /** Sprzedaż i śmieci. Zwraca true, gdy w tym ticku nie należy robić nic więcej. */
    private boolean manageInventory(Minecraft mc, LocalPlayer player) {
        // czekamy tylko, gdy otwarty jest ekwipunek albo skrzynia; pauza i czat nie blokują
        if (player.containerMenu != player.inventoryMenu || mc.screen instanceof AbstractContainerScreen<?>) return true;
        boolean full = freeSlots(player) <= config.freeSlots;
        // sprzedaż ma pierwszeństwo przed wyrzucaniem śmieci
        if ((full || forceSell) && hasOre(player)) {
            forceSell = false;
            baritone().getPathingBehavior().cancelEverything();
            attempts.clear();
            tries = 0;
            state = State.STOPPING;
            timer = TIMEOUT;
            wait = 30; // 1,5 s na zatrzymanie się
            return true;
        }
        if (forceSell) {
            forceSell = false;
            say(mc, "Nie masz w ekwipunku żadnej z zaznaczonych rud.");
        }
        if (config.dropJunk && freeSlots(player) <= 9 && dropJunk(mc, player)) {
            wait = config.delay;
            return true;
        }
        if (full) {
            stop(mc, "Ekwipunek pełny, ale nie ma w nim zaznaczonych rud. Zatrzymuję.");
            return true;
        }
        return false;
    }

    private void openShop(Minecraft mc, LocalPlayer player) {
        baritone().getPathingBehavior().cancelEverything();
        tries++;
        say(mc, "Piszę /" + config.command + " (próba " + tries + " z 3)");
        player.connection.sendCommand(config.command);
        state = State.WAIT_SHOP;
        timer = 60; // 3 s na otwarcie sklepu
        wait = config.delay;
    }

    private void mineTick(Minecraft mc, LocalPlayer player) {
        if (manageInventory(mc, player)) return;
        ItemEntity drop = findDrop(mc, player);
        if (drop != null) {
            collect(drop);
            return;
        }
        // ponowne skanowanie: gdy Baritone przestał kopać, a bez tunelu także co minutę
        rescan++;
        if ((rescan >= 100 && !baritone().getMineProcess().isActive()) || (rescan >= 1200 && !config.tunnel)) {
            mine();
        }
    }

    private void collectTick(Minecraft mc, LocalPlayer player) {
        if (manageInventory(mc, player)) return;
        if (target.isAlive() && --timer > 0) return;
        if (target.isAlive()) ignored.add(target.getId());
        ItemEntity next = findDrop(mc, player);
        if (next != null) {
            collect(next);
            return;
        }
        // wszystko zebrane: świeże skanowanie rud
        baritone().getPathingBehavior().cancelEverything();
        mine();
        state = State.MINING;
    }

    private void collect(ItemEntity drop) {
        target = drop;
        baritone().getPathingBehavior().cancelEverything();
        baritone().getCustomGoalProcess().setGoalAndPath(new GoalBlock(
                drop.blockPosition().getX(), drop.blockPosition().getY(), drop.blockPosition().getZ()));
        state = State.COLLECTING;
        timer = 200; // 10 s na jeden przedmiot
    }

    /** Najbliższa zaznaczona ruda leżąca w promieniu 16 kratek dłużej niż 2 s. */
    private ItemEntity findDrop(Minecraft mc, LocalPlayer player) {
        ItemEntity best = null;
        double bestDistance = 16 * 16;
        for (Entity entity : mc.level.entitiesForRendering()) {
            if (!(entity instanceof ItemEntity item) || !item.isAlive() || item.tickCount < 40) continue;
            if (ignored.contains(item.getId()) || !selected(itemId(item.getItem()))) continue;
            double distance = player.distanceToSqr(item);
            if (distance < bestDistance) {
                best = item;
                bestDistance = distance;
            }
        }
        return best;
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
        // w tunelu bierz też rudy stykające się po skosie
        settings.legitMineIncludeDiagonals.value = true;
        rescan = 0;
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

    public static int freeSlots(LocalPlayer player) {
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
        say(mc, mc.screen == null ? "Żadne okno się nie otworzyło."
                : "Otwarte okno: " + mc.screen.getTitle().getString());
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
