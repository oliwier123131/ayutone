package pl.autorynek;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import net.minecraft.util.Identifier;
import org.lwjgl.glfw.GLFW;

public class AutoRynekClient implements ClientModInitializer {
    @Override
    public void onInitializeClient() {
        ModConfig config = ModConfig.load();
        SellerBot bot = new SellerBot(config);
        Picker.register(config);
        KeyBinding.Category category = KeyBinding.Category.create(Identifier.of("autorynek", "main"));
        KeyBinding open = KeyBindingHelper.registerKeyBinding(
                new KeyBinding("key.autorynek.open", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_R, category));

        KeyBinding toggle = KeyBindingHelper.registerKeyBinding(
                new KeyBinding("key.autorynek.toggle", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_K, category));

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            while (toggle.wasPressed()) {
                if (client.player == null) continue;
                if (bot.isRunning()) bot.stop(client, "klawisz");
                else bot.start(client);
            }
            while (open.wasPressed()) {
                if (client.currentScreen == null && client.player != null) {
                    client.setScreen(config.buyMode ? new BuyScreen(config, bot) : new ConfigScreen(config, bot));
                }
            }
            bot.tick(client);
        });
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> bot.stop(client, null));
    }
}
