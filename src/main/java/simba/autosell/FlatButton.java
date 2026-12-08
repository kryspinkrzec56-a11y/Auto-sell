package simba.autosell;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;

import java.util.function.IntSupplier;
import java.util.function.Supplier;

/** Przycisk w stylu XYZ Client: gruba ramka i twardy cień, opcjonalnie z ikoną. */
final class FlatButton extends AbstractWidget {
    private final Supplier<String> label;
    private final IntSupplier color;
    private final Runnable action;
    private final ItemStack icon;

    FlatButton(int x, int y, int w, int h, Supplier<String> label, IntSupplier color, Runnable action) {
        this(x, y, w, h, label, color, action, ItemStack.EMPTY);
    }

    FlatButton(int x, int y, int w, int h, Supplier<String> label, IntSupplier color, Runnable action, ItemStack icon) {
        super(x, y, w, h, Component.literal(label.get()));
        this.label = label;
        this.color = color;
        this.action = action;
        this.icon = icon;
    }

    @Override
    public void onClick(MouseButtonEvent event, boolean doubleClick) {
        action.run();
    }

    @Override
    protected void renderWidget(GuiGraphics g, int mouseX, int mouseY, float delta) {
        int shift = isHovered() ? 1 : 0;
        int x = getX() + shift;
        int y = getY() + shift;
        g.fill(getX() + 2, getY() + 2, getX() + width + 2, getY() + height + 2, AutoSellScreen.INK);
        g.fill(x, y, x + width, y + height, AutoSellScreen.INK);
        g.fill(x + 1, y + 1, x + width - 1, y + height - 1, color.getAsInt());
        Font font = Minecraft.getInstance().font;
        String text = label.get();
        int textX = x + (width - font.width(text)) / 2;
        if (!icon.isEmpty()) {
            g.renderItem(icon, x + 4, y + (height - 16) / 2);
            textX = x + 24;
        }
        g.drawString(font, text, textX, y + (height - 8) / 2, AutoSellScreen.INK, false);
    }

    @Override
    protected void updateWidgetNarration(NarrationElementOutput output) {
        defaultButtonNarrationText(output);
    }
}
