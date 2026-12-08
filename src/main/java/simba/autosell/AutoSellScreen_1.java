package simba.autosell;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.ArrayList;
import java.util.List;

public class AutoSellScreen extends Screen {
    static final int INK = 0xFF161616;
    private static final int PAPER = 0xFFF4EEDC;
    private static final int YELLOW = 0xFFFFC233;
    private static final int CORAL = 0xFFFF6B5A;
    private static final int GREEN = 0xFF7BD88F;
    private static final int WHITE = 0xFFFFFFFF;

    private static final int W = 316;
    private static final int H = 222;
    private static final int RAIL = 70;
    private static final String[] TABS = {"START", "RUDY", "KOPANIE", "SKLEP"};

    private static int tab;

    private record Label(String text, int x, int y) {}

    private final Config config;
    private final Seller seller;
    private final List<Label> labels = new ArrayList<>();
    private EditBox commandBox;
    private int left;
    private int top;

    public AutoSellScreen(Config config, Seller seller) {
        super(Component.literal("XYZ AutoSell"));
        this.config = config;
        this.seller = seller;
    }

    @Override
    protected void init() {
        labels.clear();
        commandBox = null;
        left = (width - W) / 2;
        top = (height - H) / 2;
        for (int i = 0; i < TABS.length; i++) {
            int index = i;
            button(left + 8, top + 34 + i * 22, RAIL - 14, 16, TABS[i], tab == index ? YELLOW : WHITE, () -> {
                tab = index;
                rebuildWidgets();
            });
        }
        int x = left + RAIL + 8;
        int y = top + 34;
        switch (tab) {
            case 0 -> startTab(x, y);
            case 1 -> oresTab(x, y);
            case 2 -> miningTab(x, y);
            default -> shopTab(x, y);
        }
    }

    private void startTab(int x, int y) {
        button(x, y, 232, 30, seller.running() ? "■  ZATRZYMAJ" : "▶  URUCHOM AUTO SELL",
                seller.running() ? CORAL : GREEN, () -> {
                    config.save();
                    if (seller.running()) {
                        seller.stop(minecraft, "Stop.");
                        rebuildWidgets();
                    } else {
                        onClose();
                        seller.start(minecraft);
                    }
                });
        button(x, y + 40, 232, 18, "SPRZEDAJ TERAZ", YELLOW, () -> {
            onClose();
            seller.sellNow(minecraft);
        });
        label("Zaznaczone rudy:", x, y + 70);
        if (config.ores.isEmpty()) label("brak, wejdź w zakładkę RUDY", x, y + 84);
    }

    private void oresTab(int x, int y) {
        Ore[] ores = Ore.values();
        for (int i = 0; i < ores.length; i++) {
            Ore ore = ores[i];
            String name = ore == Ore.DEBRIS ? "Zgliszcza" : ore.label;
            addRenderableWidget(new FlatButton(x + (i % 2) * 118, y + (i / 2) * 36, 114, 30,
                    () -> name,
                    () -> config.ores.contains(ore) ? GREEN : WHITE,
                    () -> {
                        if (!config.ores.remove(ore)) config.ores.add(ore);
                        // zmiana rud w trakcie pracy wymaga ponownego startu
                        seller.stop(minecraft, "Zmieniono rudy. Naciśnij Start.");
                    },
                    new ItemStack(icon(ore))));
        }
    }

    private void miningTab(int x, int y) {
        addRenderableWidget(new FlatButton(x, y, 232, 20,
                () -> config.tunnel ? "TUNEL: Y = " + config.tunnelY : "TUNEL: WYŁĄCZONY",
                () -> config.tunnel ? GREEN : WHITE,
                () -> {
                    nextTunnelMode();
                    seller.stop(minecraft, "Zmieniono tryb kopania. Naciśnij Start.");
                }));
        addRenderableWidget(new FlatButton(x, y + 28, 232, 20,
                () -> "WYRZUCAJ ŚMIECI: " + (config.dropJunk ? "TAK" : "NIE"),
                () -> config.dropJunk ? GREEN : WHITE,
                () -> config.dropJunk = !config.dropJunk));
        label("Wysokości tunelu:", x, y + 62);
        label("48 - miedź     16 - żelazo", x, y + 76);
        label("0 - lapis      -59 - diament", x, y + 88);
    }

    private void shopTab(int x, int y) {
        label("Komenda sklepu", x, y + 3);
        commandBox = new EditBox(font, x + 97, y + 3, 132, 10, Component.literal("Komenda"));
        commandBox.setBordered(false);
        commandBox.setTextColor(WHITE);
        commandBox.setValue(config.command);
        commandBox.setResponder(v -> config.command = v.replace("/", "").trim());
        addRenderableWidget(commandBox);

        addRenderableWidget(new FlatButton(x, y + 24, 232, 20,
                () -> "OPÓŹNIENIE: " + config.delay + " ticków",
                () -> WHITE,
                () -> config.delay = config.delay >= 40 ? 5 : config.delay + 5));
        addRenderableWidget(new FlatButton(x, y + 52, 232, 20,
                () -> "SPRZEDAJ PRZY WOLNYCH: " + config.freeSlots,
                () -> WHITE,
                () -> config.freeSlots = (config.freeSlots + 1) % 6));
        label("Kolejność: kompas, czerwona wełna,", x, y + 86);
        label("potem shift + PPM na ikonie rudy.", x, y + 98);
    }

    private void button(int x, int y, int w, int h, String text, int color, Runnable action) {
        addRenderableWidget(new FlatButton(x, y, w, h, () -> text, () -> color, action));
    }

    private void label(String text, int x, int y) {
        labels.add(new Label(text, x, y));
    }

    private static Item icon(Ore ore) {
        return switch (ore) {
            case COAL -> Items.COAL;
            case COPPER -> Items.RAW_COPPER;
            case IRON -> Items.RAW_IRON;
            case GOLD -> Items.RAW_GOLD;
            case LAPIS -> Items.LAPIS_LAZULI;
            case REDSTONE -> Items.REDSTONE;
            case DIAMOND -> Items.DIAMOND;
            case EMERALD -> Items.EMERALD;
            case QUARTZ -> Items.QUARTZ;
            case DEBRIS -> Items.ANCIENT_DEBRIS;
        };
    }

    /** NIE -> Y=-59 -> -16 -> 0 -> 16 -> 48 -> NIE */
    private void nextTunnelMode() {
        int[] levels = {-59, -16, 0, 16, 48};
        if (!config.tunnel) {
            config.tunnel = true;
            config.tunnelY = levels[0];
            return;
        }
        for (int i = 0; i < levels.length - 1; i++) {
            if (config.tunnelY == levels[i]) {
                config.tunnelY = levels[i + 1];
                return;
            }
        }
        config.tunnel = false;
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float delta) {
        g.fill(0, 0, width, height, 0x90000000);
        g.fill(left + 6, top + 6, left + W + 6, top + H + 6, INK);
        g.fill(left - 2, top - 2, left + W + 2, top + H + 2, INK);
        g.fill(left, top, left + W, top + H, PAPER);
        g.fill(left, top, left + W, top + 24, YELLOW);
        g.fill(left, top + 24, left + W, top + 26, INK);
        g.fill(left + RAIL, top + 26, left + RAIL + 2, top + H, INK);
        if (commandBox != null) {
            g.fill(commandBox.getX() - 3, commandBox.getY() - 3,
                    commandBox.getX() + commandBox.getWidth() + 3, commandBox.getY() + 11, INK);
        }
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float delta) {
        super.render(g, mouseX, mouseY, delta);
        g.drawString(font, "XYZ", left + 8, top + 4, INK, false);
        g.drawString(font, "auto sell by simba", left + 8, top + 14, INK, false);
        String status = seller.running() ? "DZIAŁA" : "STOP";
        if (minecraft.player != null) status = "wolne: " + Seller.freeSlots(minecraft.player) + "  |  " + status;
        g.drawString(font, status, left + W - 8 - font.width(status), top + 8, INK, false);
        for (Label l : labels) g.drawString(font, l.text(), l.x(), l.y(), INK, false);
        if (tab == 0) {
            int x = left + RAIL + 8;
            int i = 0;
            for (Ore ore : config.ores) {
                g.renderItem(new ItemStack(icon(ore)), x + i++ * 20, top + 34 + 82);
            }
        }
    }

    @Override
    public void onClose() {
        config.save();
        super.onClose();
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
