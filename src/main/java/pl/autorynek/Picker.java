package pl.autorynek;

import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenMouseEvents;
import net.minecraft.client.gui.screen.ingame.GenericContainerScreen;
import net.minecraft.item.ItemStack;
import net.minecraft.screen.slot.Slot;
import net.minecraft.text.Text;

/** Wybór przedmiotu z rynku prawym przyciskiem. Taki klik nie trafia do serwera. */
public final class Picker {
    private static boolean active;

    public static void start(ModConfig config) {
        active = true;
        var client = net.minecraft.client.MinecraftClient.getInstance();
        client.player.sendMessage(Text.literal("[AutoRynek] Kliknij PRAWYM na ofercie, żeby wybrać przedmiot."), false);
        client.player.networkHandler.sendChatCommand(config.marketCommand.replaceFirst("^/", ""));
    }

    public static void register(ModConfig config) {
        ScreenEvents.AFTER_INIT.register((client, screen, w, h) -> {
            if (!active || !(screen instanceof GenericContainerScreen gui)) return;
            ScreenMouseEvents.allowMouseClick(screen).register((s, click) -> {
                if (!active || click.button() != 1) return true;
                var handler = gui.getScreenHandler();
                double left = (gui.width - 176) / 2.0;
                double top = (gui.height - (114 + handler.getRows() * 18)) / 2.0;
                for (int i = 0; i < handler.getRows() * 9; i++) {
                    Slot slot = handler.getSlot(i);
                    double dx = click.x() - left - slot.x, dy = click.y() - top - slot.y;
                    ItemStack stack = slot.getStack();
                    if (dx < 0 || dx >= 16 || dy < 0 || dy >= 16 || stack.isEmpty()) continue;
                    ModConfig.Target t = new ModConfig.Target();
                    ItemFingerprint f = ItemFingerprint.of(stack);
                    // usuń linie dopisane przez rynek (cena, sprzedawca, czas)
                    var lore = f.lore().stream().filter(l -> !PriceParser.norm(l)
                            .matches(".*(cena|koszt|kwota|sprzeda|wystawi|wygasa|czas|kliknij|\\$|zł).*")).toList();
                    t.item = new ItemFingerprint(f.id(), f.name(), lore, f.enchants(), f.model());
                    config.targets.add(0, t);
                    config.save();
                    active = false;
                    client.player.closeHandledScreen();
                    client.player.sendMessage(Text.literal("[AutoRynek] Wybrano. Naciśnij R i wpisz cenę."), false);
                    break;
                }
                return false;
            });
        });
    }
}
