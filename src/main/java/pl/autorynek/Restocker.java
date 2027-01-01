package pl.autorynek;

import net.minecraft.block.ShulkerBoxBlock;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.ingame.HandledScreen;
import net.minecraft.client.gui.screen.ingame.InventoryScreen;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.ContainerComponent;
import net.minecraft.item.BlockItem;
import net.minecraft.item.ItemStack;
import net.minecraft.screen.ScreenHandler;
import net.minecraft.screen.slot.SlotActionType;
import net.minecraft.util.Hand;

import java.util.HashSet;
import java.util.Set;

/** Uzupełnia ekwipunek z shulkerów w ekwipunku, otwieranych w powietrzu. */
public class Restocker {
    public enum Result { RUNNING, DONE, FAIL }
    private enum Phase { START, USE, WAIT_SHULKER, TAKE }

    private Phase phase;
    private ItemFingerprint item;
    private int wait, timeout, taken;
    private final Set<Integer> tried = new HashSet<>();
    public String error = "";

    public void begin(ItemFingerprint item) {
        this.item = item;
        phase = Phase.START;
        wait = 10;
        taken = 0;
        tried.clear();
    }

    private static boolean isShulker(ItemStack s) {
        return s.getItem() instanceof BlockItem b && b.getBlock() instanceof ShulkerBoxBlock;
    }

    private boolean hasItem(ItemStack s) {
        ContainerComponent c = s.get(DataComponentTypes.CONTAINER);
        return c != null && c.streamNonEmpty().anyMatch(item::matchesExact);
    }

    /** Najpierw shulker, w którym widać przedmiot, potem po kolei pozostałe. */
    private int nextShulker(MinecraftClient client) {
        int other = -1;
        for (int i = 0; i < 36; i++) {
            ItemStack s = client.player.getInventory().getStack(i);
            if (tried.contains(i) || !isShulker(s)) continue;
            if (hasItem(s)) return i;
            if (other < 0) other = i;
        }
        return other;
    }

    private Result fail(MinecraftClient client, String why) {
        if (client.currentScreen instanceof HandledScreen<?>) client.player.closeHandledScreen();
        error = why;
        return Result.FAIL;
    }

    private Result pause(Phase next) {
        phase = next;
        wait = 10;
        timeout = 100;
        return Result.RUNNING;
    }

    public Result tick(MinecraftClient client) {
        if (wait > 0) {
            wait--;
            return Result.RUNNING;
        }
        var inv = client.player.getInventory();
        boolean container = client.currentScreen instanceof HandledScreen<?> hs
                && !(hs instanceof InventoryScreen) && hs.getScreenHandler().slots.size() >= 63;
        switch (phase) {
            case START -> {
                if (client.currentScreen != null) return Result.RUNNING;
                int i = nextShulker(client);
                if (i < 0) return fail(client, "w żadnym shulkerze w ekwipunku nie ma wybranego przedmiotu");
                if (i < 9) {
                    inv.setSelectedSlot(i);
                    tried.add(i);
                } else {
                    int sel = inv.getSelectedSlot();
                    client.interactionManager.clickSlot(client.player.playerScreenHandler.syncId, i,
                            sel, SlotActionType.SWAP, client.player);
                    if (tried.contains(sel)) tried.add(i);
                    tried.add(sel);
                }
                return pause(Phase.USE);
            }
            case USE -> {
                if (!isShulker(client.player.getMainHandStack())) return fail(client, "nie mam shulkera w ręce");
                // samo użycie przedmiotu: nigdy nie stawia bloku
                client.interactionManager.interactItem(client.player, Hand.MAIN_HAND);
                return pause(Phase.WAIT_SHULKER);
            }
            case WAIT_SHULKER -> {
                if (container) return pause(Phase.TAKE);
                if (--timeout <= 0) return fail(client, "shulker się nie otworzył");
                return Result.RUNNING;
            }
            case TAKE -> {
                if (!container) return fail(client, "okno zostało zamknięte");
                ScreenHandler h = ((HandledScreen<?>) client.currentScreen).getScreenHandler();
                if (inv.getEmptySlot() >= 0) {
                    for (int i = 0; i < h.slots.size() - 36; i++) {
                        if (!item.matchesExact(h.slots.get(i).getStack())) continue;
                        client.interactionManager.clickSlot(h.syncId, i, 0, SlotActionType.QUICK_MOVE, client.player);
                        taken++;
                        wait = 6;
                        return Result.RUNNING;
                    }
                }
                client.player.closeHandledScreen();
                if (taken > 0) return Result.DONE;
                if (inv.getEmptySlot() < 0) return fail(client, "brak wolnego miejsca w ekwipunku");
                phase = Phase.START; // w tym nie ma, sprawdź następny
                wait = 10;
                return Result.RUNNING;
            }
        }
        return Result.RUNNING;
    }
}
