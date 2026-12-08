package simba.autosell;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandManager;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.minecraft.client.KeyMapping;
import org.lwjgl.glfw.GLFW;

public class AutoSellMod implements ClientModInitializer {
    private boolean openRequested;

    @Override
    public void onInitializeClient() {
        Config config = Config.load();
        Seller seller = new Seller(config);
        KeyMapping menuKey = KeyBindingHelper.registerKeyBinding(new KeyMapping(
                "key.autosell.menu", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_RIGHT_SHIFT, KeyMapping.Category.MISC));

        ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) -> dispatcher.register(
                ClientCommandManager.literal("autosell").executes(context -> {
                    // czat zamyka się po komendzie, więc menu otwieramy w następnym ticku
                    openRequested = true;
                    return 1;
                })));

        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            while (menuKey.consumeClick()) {
                openRequested = true;
            }
            if (openRequested && mc.screen == null) {
                openRequested = false;
                mc.setScreen(new AutoSellScreen(config, seller));
            }
            seller.tick(mc);
        });
    }
}
