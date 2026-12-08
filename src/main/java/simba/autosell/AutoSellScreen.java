package simba.autosell;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

public class AutoSellScreen extends Screen {
    private final Config config;
    private final Seller seller;

    public AutoSellScreen(Config config, Seller seller) {
        super(Component.literal("AutoSell"));
        this.config = config;
        this.seller = seller;
    }

    @Override
    protected void init() {
        int left = width / 2 - 155;
        int y = 30;

        Ore[] ores = Ore.values();
        for (int i = 0; i < ores.length; i++) {
            Ore ore = ores[i];
            addRenderableWidget(Button.builder(oreText(ore), b -> {
                if (!config.ores.remove(ore)) config.ores.add(ore);
                b.setMessage(oreText(ore));
                // zmiana rud w trakcie pracy wymaga ponownego startu
                seller.stop(minecraft, "Zmieniono rudy. Naciśnij Start.");
                rebuildWidgets();
            }).bounds(left + (i % 2) * 160, y + (i / 2) * 22, 150, 20).build());
        }
        y += 5 * 22 + 16;

        EditBox command = new EditBox(font, left, y, 150, 20, Component.literal("Komenda"));
        command.setValue(config.command);
        command.setResponder(v -> config.command = v.replace("/", "").trim());
        addRenderableWidget(command);

        addRenderableWidget(Button.builder(tunnelText(), b -> {
            nextTunnelMode();
            b.setMessage(tunnelText());
            seller.stop(minecraft, "Zmieniono tryb kopania. Naciśnij Start.");
            rebuildWidgets();
        }).bounds(left + 160, y, 150, 20).build());

        y += 26;

        addRenderableWidget(Button.builder(delayText(), b -> {
            config.delay = config.delay >= 40 ? 5 : config.delay + 5;
            b.setMessage(delayText());
        }).bounds(left, y, 150, 20).build());

        addRenderableWidget(Button.builder(freeText(), b -> {
            config.freeSlots = (config.freeSlots + 1) % 6;
            b.setMessage(freeText());
        }).bounds(left + 160, y, 150, 20).build());
        y += 30;

        addRenderableWidget(Button.builder(Component.literal(seller.running() ? "§cStop" : "§aStart"), b -> {
            config.save();
            if (seller.running()) {
                seller.stop(minecraft, "Stop.");
                rebuildWidgets();
            } else {
                onClose();
                seller.start(minecraft);
            }
        }).bounds(left + 160, y, 150, 20).build());

        addRenderableWidget(Button.builder(junkText(), b -> {
            config.dropJunk = !config.dropJunk;
            b.setMessage(junkText());
        }).bounds(left, y, 150, 20).build());

        addRenderableWidget(Button.builder(Component.literal("Sprzedaj teraz"), b -> {
            onClose();
            seller.sellNow(minecraft);
        }).bounds(left, y + 22, 310, 20).build());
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

    private Component tunnelText() {
        return Component.literal("Tunel: " + (config.tunnel ? "§aY=" + config.tunnelY : "§7NIE"));
    }

    private Component junkText() {
        return Component.literal("Wyrzucaj śmieci: " + (config.dropJunk ? "§aTAK" : "§7NIE"));
    }

    private Component oreText(Ore ore) {
        return Component.literal(ore.label + ": " + (config.ores.contains(ore) ? "§aTAK" : "§7NIE"));
    }

    private Component delayText() {
        return Component.literal("Opóźnienie: " + config.delay + " ticków");
    }

    private Component freeText() {
        return Component.literal("Sprzedaj przy wolnych: " + config.freeSlots);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float delta) {
        super.render(g, mouseX, mouseY, delta);
        String title = "AutoSell by simba";
        if (minecraft.player != null) title += " | wolne sloty: " + Seller.freeSlots(minecraft.player);
        g.drawCenteredString(font, title, width / 2, 12, 0xFFFFFFFF);
        g.drawString(font, "Komenda sklepu", width / 2 - 155, 144, 0xFFAAAAAA);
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
