package pl.autorynek;

import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.ingame.GenericContainerScreen;
import net.minecraft.item.ItemStack;
import net.minecraft.screen.GenericContainerScreenHandler;
import net.minecraft.screen.slot.SlotActionType;
import net.minecraft.text.Text;

import java.io.IOException;
import java.nio.file.Files;
import java.util.List;
import java.util.OptionalLong;
import java.util.concurrent.ThreadLocalRandom;
import java.util.regex.Pattern;

/** Na rynku NIGDY nie klika ofert, jedynie przycisk następnej strony. */
public class SellerBot {
    private enum State { IDLE, WAIT_SCREEN, READ, MOVE, SELL, VERIFY, COOLDOWN, RESTOCK, CONFIRM }
    private static final int MAX_PAGES = 200;

    private final ModConfig config;
    private final Restocker restocker = new Restocker();
    private final StringBuilder debug = new StringBuilder();
    private State state = State.IDLE;
    private boolean running;
    private int wait, timeout, stable, index, listed, page, found, priced, countBefore, qty, bought;
    private long paid;
    private String lastSig = "", previousPage = "";
    private int retries, nextButton, firstPageOffers, lastPageOffers;
    private ModConfig.Target target;
    private Screen marketScreen;
    private long bestTotal, price;
    private int bestCount;
    private boolean bestIsOwn;
    private String status = "Gotowy";

    public SellerBot(ModConfig config) {
        this.config = config;
    }

    public boolean isRunning() { return running; }
    public String status() {
        return running && state == State.COOLDOWN ? "(za " + (wait / 20) + " s) " + status : status;
    }
    public int listed() { return listed; }

    public void start(MinecraftClient client) {
        if (config.targets.isEmpty()) {
            say(client, "Najpierw wybierz przedmiot.");
            return;
        }
        running = true;
        state = State.IDLE;
        listed = 0;
        bought = 0;
        index = 0;
        wait = 10;
        say(client, "Włączony.");
    }

    public void stop(MinecraftClient client, String reason) {
        running = false;
        state = State.IDLE;
        marketScreen = null;
        if (reason != null) say(client, "Zatrzymany: " + reason);
    }

    private void say(MinecraftClient client, String msg) {
        status = msg;
        log(msg);
        if (client.player != null) client.player.sendMessage(Text.literal("[AutoRynek] " + msg), false);
    }

    /** Dziennik działań bota w config/autorynek-log.txt */
    private static void log(String line) {
        try {
            Files.writeString(FabricLoader.getInstance().getConfigDir().resolve("autorynek-log.txt"),
                    java.time.LocalTime.now() + " " + line + "\n",
                    java.nio.file.StandardOpenOption.CREATE, java.nio.file.StandardOpenOption.APPEND);
        } catch (IOException e) {
            System.err.println("[AutoRynek] " + e.getMessage());
        }
    }

    private int delay() {
        return ThreadLocalRandom.current().nextInt(config.delayMin(), config.delayMax() + 1);
    }

    private void next(State s) {
        state = s;
        wait = delay();
    }

    private void cooldown() {
        state = State.COOLDOWN;
        int base = config.pauseSeconds() * 20;
        wait = base + ThreadLocalRandom.current().nextInt(base / 4 + 1);
        index++;
    }

    private static String command(String s) {
        String c = s.trim();
        return c.startsWith("/") ? c.substring(1) : c;
    }

    public void tick(MinecraftClient client) {
        if (!running || client.player == null || client.interactionManager == null) return;
        if (!client.player.isAlive()) {
            stop(client, "śmierć postaci");
            return;
        }
        if (state == State.RESTOCK) {
            Restocker.Result result = restocker.tick(client);
            if (result == Restocker.Result.DONE) next(State.IDLE);
            else if (result == Restocker.Result.FAIL) stop(client, restocker.error);
            return;
        }
        if (state == State.CONFIRM) {
            confirm(client);
            return;
        }
        if (state == State.WAIT_SCREEN) {
            awaitScreen(client);
            return;
        }
        if (state == State.READ) {
            if (client.currentScreen instanceof GenericContainerScreen screen) {
                marketScreen = screen; // serwer może otworzyć nowe okno dla kolejnej strony
                read(client);
            } else if (client.currentScreen != null || --timeout < 0) {
                stop(client, "rynek został zamknięty");
            }
            return;
        }
        if (client.currentScreen != null) return;
        if (wait > 0) {
            wait--;
            return;
        }
        switch (state) {
            case IDLE -> openMarket(client);
            case MOVE -> moveItem(client);
            case SELL -> sell(client);
            case VERIFY -> verify(client);
            case COOLDOWN -> next(State.IDLE);
            default -> { }
        }
    }

    private int findSlot(MinecraftClient client) {
        for (int i = 0; i < 36; i++) {
            ItemStack s = client.player.getInventory().getStack(i);
            int need = Math.min(target.quantity, s.getMaxCount()); // np. miecz: zawsze 1 sztuka
            if (target.item.matchesExact(s) && s.getCount() >= need) {
                qty = need;
                return i;
            }
        }
        return -1;
    }

    private void openMarket(MinecraftClient client) {
        if (config.buyMode) {
            if (config.buyLimit > 0 && bought >= config.buyLimit) {
                stop(client, "osiągnięto limit zakupów");
                return;
            }
            var wanted = config.targets.stream().filter(t -> t.maxBuyPrice > 0).toList();
            if (wanted.isEmpty()) {
                stop(client, "ustaw cenę w polu 'Kupuj do'");
                return;
            }
            target = wanted.get(Math.floorMod(index, wanted.size()));
            scan(client);
            return;
        }
        boolean any = false;
        for (int n = 0; n < config.targets.size() && !any; n++) {
            target = config.targets.get(Math.floorMod(index, config.targets.size()));
            any = findSlot(client) >= 0;
            if (!any) index++;
        }
        if (!any && config.shulkers) {
            restocker.begin(target.item);
            status = "Pobieram z shulkerów";
            state = State.RESTOCK;
            return;
        }
        if (!any) {
            stop(client, "za mało wybranych przedmiotów w jednym stacku");
            return;
        }
        scan(client);
    }

    private void scan(MinecraftClient client) {
        page = 1;
        found = 0;
        priced = 0;
        bestTotal = 0;
        bestCount = 1;
        bestIsOwn = false;
        previousPage = "";
        debug.setLength(0);
        if (config.fixedPrice && !config.buyMode) {
            page = 0;
            price = target.minUnitPrice * qty;
            next(State.MOVE);
            return;
        }
        client.player.networkHandler.sendChatCommand(command(config.marketCommand));
        status = "Otwieram rynek";
        state = State.WAIT_SCREEN;
        timeout = 100;
    }

    private void awaitScreen(MinecraftClient client) {
        if (client.currentScreen instanceof GenericContainerScreen screen
                && PriceParser.norm(screen.getTitle().getString())
                .contains(PriceParser.norm(config.marketTitle))) {
            marketScreen = screen;
            startRead();
        } else if (--timeout <= 0) {
            say(client, "Rynek się nie otworzył (sprawdź filtr tytułu).");
            cooldown();
        }
    }

    private void startRead() {
        state = State.READ;
        wait = Math.max(10, delay()); // także w Turbo serwer musi zdążyć zmienić stronę
        timeout = 100;
        stable = 0;
        lastSig = "";
    }

    private static String signature(GenericContainerScreenHandler h) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < (h.getRows() - 1) * 9; i++) {
            ItemStack s = h.getSlot(i).getStack();
            if (s.isEmpty()) continue;
            sb.append(i).append(s.getItem()).append(s.getName().getString()).append(s.getCount())
                    .append(PriceParser.totalPrice(ItemFingerprint.loreOf(s), List.of(), s.getCount()));
        }
        return sb.toString();
    }

    /** Czyta stronę od razu, gdy jej zawartość przestanie się zmieniać. */
    private void read(MinecraftClient client) {
        GenericContainerScreenHandler h = ((GenericContainerScreen) marketScreen).getScreenHandler();
        String sig = signature(h);
        stable = sig.equals(lastSig) ? stable + 1 : 0;
        lastSig = sig;
        timeout--;
        if (wait > 0) {
            wait--;
            return;
        }
        boolean fresh = !sig.isEmpty() && !sig.equals(previousPage);
        boolean loaded = fresh && (stable >= 5 || timeout <= 0);
        if (!loaded) {
            if (timeout <= 0) pageStuck(client, h, sig);
            return;
        }
        retries = 0;
        int pricedBefore = priced;
        int size = h.getRows() * 9;
        String me = client.getSession().getUsername().toLowerCase(java.util.Locale.ROOT);
        Pattern mine = Pattern.compile("(?<![a-z0-9_])" + Pattern.quote(PriceParser.norm(me)) + "(?![a-z0-9_])");
        int nextSlot = -1;
        for (int i = 0; i < size; i++) {
            ItemStack stack = h.getSlot(i).getStack();
            if (stack.isEmpty()) continue;
            List<String> lore = ItemFingerprint.loreOf(stack);
            OptionalLong total = PriceParser.totalPrice(lore, target.item.lore(), stack.getCount());
            String name = PriceParser.norm(ItemFingerprint.clean(stack.getName().getString()));
            String text = PriceParser.norm(String.join(" ", lore));
            boolean same = target.item.matchesMarket(stack);
            if (page == 1) {
                debug.append("SLOT ").append(i).append(" | ").append(stack.getItem()).append(" | ").append(name)
                        .append(" | cena=").append(total).append(" | pasuje=").append(same)
                        .append("\n    ").append(lore).append('\n');
            }
            if (i >= size - 9 && total.isEmpty() && !same
                    && name.matches(".*(następn|nastepn|dalej|next|>|»|→|➡).*")
                    && !text.matches(".*(cena|koszt|kwota|sprzeda|\\$|zł).*")) {
                nextSlot = i;
                continue;
            }
            if (total.isEmpty()) continue;
            priced++;
            if (!same) continue;
            found++;
            boolean own = lore.stream().map(PriceParser::norm)
                    .anyMatch(l -> (l.contains("sprzeda") || l.contains("wystawi")) && mine.matcher(l).find());
            if (config.buyMode) {
                if (own || i >= size - 9 || total.getAsLong() > target.maxBuyPrice * stack.getCount()) continue;
                if (client.player.getInventory().getEmptySlot() < 0) {
                    stop(client, "pełny ekwipunek");
                    return;
                }
                countBefore = countMarket(client);
                paid = total.getAsLong();
                client.interactionManager.clickSlot(h.syncId, i, 0, SlotActionType.PICKUP, client.player);
                state = State.CONFIRM;
                wait = 20;
                timeout = 60;
                return;
            }
            double unit = (double) total.getAsLong() / stack.getCount();
            double best = bestTotal == 0 ? Double.MAX_VALUE : (double) bestTotal / bestCount;
            if (unit < best || (unit == best && own)) {
                bestTotal = total.getAsLong();
                bestCount = stack.getCount();
                bestIsOwn = own;
            }
        }
        lastPageOffers = priced - pricedBefore;
        if (page == 1) firstPageOffers = lastPageOffers;
        nextButton = nextSlot;
        status = "Strona " + page + ", pasujące oferty: " + found;
        if (nextSlot >= 0 && page < MAX_PAGES) {
            client.interactionManager.clickSlot(h.syncId, nextSlot, 0, SlotActionType.PICKUP, client.player);
            previousPage = sig;
            page++;
            startRead();
        } else {
            finish(client);
        }
    }

    /** Strona się nie zmieniła: ponów kliknięcie, a przy niepełnym skanie nic nie wystawiaj. */
    private void pageStuck(MinecraftClient client, GenericContainerScreenHandler h, String sig) {
        if (page == 1) {
            finish(client); // pusty rynek
            return;
        }
        if (sig.equals(previousPage) && retries < 3) {
            retries++;
            client.interactionManager.clickSlot(h.syncId, nextButton, 0, SlotActionType.PICKUP, client.player);
            startRead();
            wait += retries * 20;
            return;
        }
        if (sig.equals(previousPage) && lastPageOffers < firstPageOffers) {
            page--; // niepełna strona to ostatnia strona
            finish(client);
            return;
        }
        page--;
        say(client, "Rynek przewinął się tylko do strony " + page + ", używam tego, co znalazłem.");
        finish(client);
    }

    private void finish(MinecraftClient client) {
        client.player.closeHandledScreen();
        marketScreen = null;
        if (config.buyMode) {
            say(client, "Brak okazji (stron: " + page + ")");
            cooldown();
            return;
        }
        if (bestTotal == 0) {
            try {
                Files.writeString(FabricLoader.getInstance().getConfigDir().resolve("autorynek-debug.txt"),
                        "SZUKANY: " + target.item + "\n" + debug);
            } catch (IOException e) {
                say(client, "Nie udało się zapisać pliku diagnostycznego.");
            }
            say(client, "Brak identycznych ofert (strony: " + page + ", odczytane ceny: " + priced
                    + "). Zapisałem config/autorynek-debug.txt");
            cooldown();
            return;
        }
        log("Najtańsza oferta: " + bestTotal + " za " + bestCount + " szt., pasujących: " + found + ", stron: " + page);
        long scaled = bestTotal * qty;
        price = bestIsOwn ? scaled / bestCount : (scaled - 1) / bestCount;
        long floor = target.minUnitPrice * qty;
        if (price < floor) {
            say(client, "Nieopłacalne: " + price + " < " + floor + " (ofert: " + found + ")");
            cooldown();
            return;
        }
        next(State.MOVE);
    }

    private int countMarket(MinecraftClient client) {
        int sum = 0;
        for (int i = 0; i < 36; i++) {
            ItemStack s = client.player.getInventory().getStack(i);
            if (target.item.matchesMarket(s)) sum += s.getCount();
        }
        return sum;
    }

    /** Potwierdza tylko w małym oknie, w którym widać ten przedmiot i cenę w limicie. */
    private void confirm(MinecraftClient client) {
        if (wait > 0) {
            wait--;
            return;
        }
        if (countMarket(client) > countBefore) {
            if (client.currentScreen != null) client.player.closeHandledScreen();
            bought++;
            say(client, "Kupiono za " + paid);
            cooldown();
            return;
        }
        if (timeout > 0 && client.currentScreen instanceof GenericContainerScreen gui
                && (gui.getScreenHandler().getRows() <= 3
                || PriceParser.norm(gui.getTitle().getString()).matches(".*(potwierd|zakup|kupn).*"))) {
            var h = gui.getScreenHandler();
            boolean seen = false;
            int button = -1;
            for (int i = 0; i < h.getRows() * 9; i++) {
                ItemStack s = h.getSlot(i).getStack();
                if (s.isEmpty()) continue;
                var price = PriceParser.totalPrice(ItemFingerprint.loreOf(s), target.item.lore(), s.getCount());
                if (price.isPresent() && price.getAsLong() > paid) {
                    stop(client, "cena w potwierdzeniu jest wyższa, nie kupuję");
                    return;
                }
                var f = ItemFingerprint.of(s);
                boolean same = f.id().equals(target.item.id()) && f.name().equals(target.item.name());
                if (same) seen = true;
                String n = PriceParser.norm(ItemFingerprint.clean(s.getName().getString()));
                boolean named = n.matches(".*(potwierd|zakup|kup|akceptuj|✔|✓).*") || n.matches("\\W*tak\\W*");
                boolean green = s.getItem().toString().matches(".*(lime|green)_.*");
                boolean cancel = n.matches(".*(anuluj|odrzu|rezygn|nie ).*")
                        || s.getItem().toString().contains("red_");
                if (!same && !cancel && (named || green) && (button < 0 || named)) button = i;
            }
            if ((seen || PriceParser.norm(gui.getTitle().getString()).matches(".*(potwierd|zakup|kupn).*"))
                    && button >= 0) {
                client.interactionManager.clickSlot(h.syncId, button, 0, SlotActionType.PICKUP, client.player);
                timeout = 0;
                wait = 40;
                return;
            }
        }
        if (--timeout < -1) {
            dumpScreen(client);
            stop(client, "zakup niepotwierdzony, wyślij plik config/autorynek-debug.txt");
        }
    }

    private void dumpScreen(MinecraftClient client) {
        StringBuilder out = new StringBuilder("OKNO POTWIERDZENIA\n");
        if (client.currentScreen instanceof GenericContainerScreen gui) {
            var h = gui.getScreenHandler();
            out.append(gui.getTitle().getString()).append(" rzędy=").append(h.getRows()).append('\n');
            for (int i = 0; i < h.getRows() * 9; i++) {
                ItemStack s = h.getSlot(i).getStack();
                if (!s.isEmpty()) out.append(i).append(' ').append(s.getItem()).append(" | ")
                        .append(s.getName().getString()).append(" | ").append(ItemFingerprint.loreOf(s)).append('\n');
            }
        }
        try {
            Files.writeString(FabricLoader.getInstance().getConfigDir().resolve("autorynek-debug.txt"), out);
        } catch (IOException e) {
            say(client, "Nie udało się zapisać pliku diagnostycznego.");
        }
    }

    private void moveItem(MinecraftClient client) {
        int slot = findSlot(client);
        if (slot < 0) {
            StringBuilder seen = new StringBuilder("SZUKANY: " + target.item);
            for (int i = 0; i < 36; i++) {
                ItemStack s = client.player.getInventory().getStack(i);
                if (!s.isEmpty()) seen.append("\nslot ").append(i).append(" x").append(s.getCount())
                        .append(' ').append(ItemFingerprint.of(s));
            }
            log(seen.toString());
            say(client, "Po sprawdzeniu rynku nie widzę przedmiotu. Wyślij config/autorynek-log.txt");
            cooldown();
            return;
        }
        if (slot < 9) {
            client.player.getInventory().setSelectedSlot(slot);
        } else {
            client.interactionManager.clickSlot(client.player.playerScreenHandler.syncId, slot,
                    client.player.getInventory().getSelectedSlot(), SlotActionType.SWAP, client.player);
        }
        next(State.SELL);
    }

    private void sell(MinecraftClient client) {
        ItemStack held = client.player.getMainHandStack();
        if (!target.item.matchesExact(held) || held.getCount() < qty
                || price < target.minUnitPrice * qty) {
            say(client, "Przedmiot w ręce się zmienił, pomijam.");
            cooldown();
            return;
        }
        countBefore = countTarget(client);
        log("Komenda: " + config.sellTemplate + " | ilość=" + qty + " cena=" + price);
        client.player.networkHandler.sendChatCommand(command(config.sellTemplate
                .replace("{amount}", String.valueOf(qty))
                .replace("{price}", String.valueOf(price))));
        status = "Sprawdzam, czy serwer przyjął ofertę";
        state = State.VERIFY;
        wait = 60;
    }

    private int countTarget(MinecraftClient client) {
        int sum = 0;
        for (int i = 0; i < 36; i++) {
            ItemStack s = client.player.getInventory().getStack(i);
            if (target.item.matchesExact(s)) sum += s.getCount();
        }
        return sum;
    }

    /** Oferta liczy się tylko wtedy, gdy przedmiot zniknął z ekwipunku. */
    private void verify(MinecraftClient client) {
        if (countTarget(client) >= countBefore) {
            // pełny rynek: czekamy, aż coś się sprzeda, i próbujemy ponownie
            say(client, "Oferta nieprzyjęta (pełny rynek?). Spróbuję ponownie za około minutę.");
            cooldown();
            wait = 1200 + ThreadLocalRandom.current().nextInt(300);
            return;
        }
        listed++;
        say(client, "Wystawiono za " + price + " (ofert: " + found + ", stron: " + page + ")");
        cooldown();
    }
}
