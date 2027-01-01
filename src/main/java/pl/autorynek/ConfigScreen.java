package pl.autorynek;

import net.minecraft.client.gui.Click;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.registry.Registries;
import net.minecraft.util.Identifier;
import net.minecraft.text.Text;

public class ConfigScreen extends Screen {
    private static final int W = 340, H = 220;
    private static final String[] SPEEDS = {"Spokojny", "Szybki", "Turbo"};

    private final ModConfig config;
    private final SellerBot bot;
    private ModConfig.Target edited;
    private boolean advanced;
    private TextFieldWidget qty, min, limit, market, title, sell;
    private int x, y;
    private final long opened = System.currentTimeMillis();

    public ConfigScreen(ModConfig config, SellerBot bot) {
        super(Text.literal("AutoRynek"));
        this.config = config;
        this.bot = bot;
        if (!config.targets.isEmpty()) edited = config.targets.get(0);
    }

    @Override
    protected void init() {
        x = (width - W) / 2;
        y = (height - H) / 2;
        qty = min = market = title = sell = limit = null;
        if (advanced) {
            market = field(x + 12, y + 44, 316, config.marketCommand);
            title = field(x + 12, y + 74, 316, config.marketTitle);
            sell = field(x + 12, y + 104, 316, config.sellTemplate);
        } else {
            qty = field(x + 188, y + 70, 60, edited == null ? "1" : String.valueOf(edited.quantity));
            min = field(x + 188, y + 108, 140, edited == null ? "10000" : String.valueOf(config.buyMode ? edited.maxBuyPrice : edited.minUnitPrice));
            if (config.buyMode) limit = field(x + 260, y + 70, 68, String.valueOf(config.buyLimit));
            button(config.buyMode ? "§bKUPNO" : "§eSPRZEDAŻ", x + 100, y + 3, 90, () -> {
                apply();
                if (bot.isRunning()) bot.stop(client, "zmiana trybu");
                config.buyMode = !config.buyMode;
                config.save();
                client.setScreen(new BuyScreen(config, bot));
            });
            button("Tempo: " + SPEEDS[config.speed], x + 188, y + 130, 140, () -> {
                apply();
                config.speed = (config.speed + 1) % 3;
                clearAndInit();
            });
            if (config.buyMode) button("Wybierz z rynku", x + 12, y + 140, 90, () -> {
                close();
                Picker.start(config);
            });
            else button(config.fixedPrice ? "Tryb: stała cena" : "Tryb: rynek", x + 12, y + 140, 122, () -> {
                apply();
                config.fixedPrice = !config.fixedPrice;
                config.save();
                clearAndInit();
            });
        }
        button(bot.isRunning() ? "§c■ STOP" : "§a▶ START", x + 12, y + 190, 150, () -> {
            apply();
            if (bot.isRunning()) bot.stop(client, "przez użytkownika");
            else bot.start(client);
            close();
        });
        button(advanced ? "Wróć" : "Komendy", x + 168, y + 190, 78, () -> {
            apply();
            advanced = !advanced;
            clearAndInit();
        });
        button("Zapisz", x + 250, y + 190, 78, this::close);
    }

    private void button(String label, int bx, int by, int w, Runnable action) {
        addDrawableChild(ButtonWidget.builder(Text.literal(label), b -> action.run())
                .dimensions(bx, by, w, 20).build());
    }

    private TextFieldWidget field(int fx, int fy, int w, String value) {
        TextFieldWidget f = new TextFieldWidget(textRenderer, fx, fy, w, 16, Text.empty());
        f.setMaxLength(128);
        f.setText(value);
        return addDrawableChild(f);
    }

    private static long number(TextFieldWidget f, long fallback) {
        return PriceParser.parseNumber(f.getText()).orElse(fallback);
    }

    private void apply() {
        if (market != null) {
            config.marketCommand = market.getText();
            config.marketTitle = title.getText();
            config.sellTemplate = sell.getText();
        }
        if (qty != null) {
            if (edited != null) {
                edited.quantity = (int) Math.min(99, number(qty, edited.quantity));
                if (config.buyMode) edited.maxBuyPrice = min.getText().isBlank() ? 0 : number(min, 0);
                else edited.minUnitPrice = number(min, edited.minUnitPrice);
            }
        }
        if (limit != null) config.buyLimit = limit.getText().trim().equals("0") ? 0
                : (int) Math.max(1, Math.min(10000, number(limit, 1)));
        config.save();
    }

    private ModConfig.Target targetFor(ItemStack stack) {
        return config.targets.stream().filter(t -> t.item.matchesExact(stack)).findFirst().orElse(null);
    }

    private int slotX(int slot) { return x + 12 + (slot % 9) * 18; }
    private int slotY(int slot) { return slot < 9 ? y + 112 : y + 50 + (slot / 9 - 1) * 18; }

    private int slotAt(double mx, double my) {
        if (advanced) return -1;
        for (int s = 0; s < 36; s++) {
            if (mx >= slotX(s) && mx < slotX(s) + 17 && my >= slotY(s) && my < slotY(s) + 17) return s;
        }
        return -1;
    }

    private static ItemStack icon(ModConfig.Target t) {
        return new ItemStack(Registries.ITEM.get(Identifier.of(t.item.id())));
    }

    /** Lista wybranych przedmiotów w trybie kupna (do 4 najnowszych). */
    private int pickedAt(double mx, double my) {
        if (advanced || !config.buyMode || my < y + 142 || my >= y + 159 || mx < x + 106) return -1;
        int i = (int) ((mx - x - 106) / 18);
        return i < Math.min(4, config.targets.size()) ? i : -1;
    }

    @Override
    public boolean mouseClicked(Click click, boolean doubled) {
        int picked = pickedAt(click.x(), click.y());
        if (picked >= 0) {
            apply();
            if (click.button() == 1) {
                config.targets.remove(picked);
                edited = config.targets.isEmpty() ? null : config.targets.get(0);
            } else {
                edited = config.targets.get(picked);
            }
            config.save();
            clearAndInit();
            return true;
        }
        if (!advanced && !config.buyMode && click.button() == 0 && click.x() >= x + 137 && click.x() < x + 180
                && click.y() >= y + 140 && click.y() < y + 160) {
            apply();
            config.shulkers = !config.shulkers;
            config.save();
            return true;
        }
        int slot = slotAt(click.x(), click.y());
        if (slot >= 0 && click.button() == 0 && client.player != null) {
            ItemStack stack = client.player.getInventory().getStack(slot);
            if (!stack.isEmpty()) {
                apply();
                ModConfig.Target t = targetFor(stack);
                if (t == null) {
                    t = new ModConfig.Target();
                    t.item = ItemFingerprint.of(stack);
                    config.targets.add(t);
                    edited = t;
                } else if (t == edited) {
                    config.targets.remove(t);
                    edited = config.targets.isEmpty() ? null : config.targets.get(0);
                } else {
                    edited = t;
                }
                config.save();
                clearAndInit();
                return true;
            }
        }
        return super.mouseClicked(click, doubled);
    }

    private void label(DrawContext c, String s, int lx, int ly, int color) {
        c.drawTextWithShadow(textRenderer, s, lx, ly, color);
    }

    @Override
    public void renderBackground(DrawContext c, int mouseX, int mouseY, float delta) {
        super.renderBackground(c, mouseX, mouseY, delta);
        long now = System.currentTimeMillis();
        int rgb = 0xFFB52E;
        Fx.panel(c, x, y, W, H, rgb, opened);
        c.fill(x + 6, y + 164, x + W - 6, y + 184, 0xFF1B1F27);
        if (bot.isRunning()) {
            int run = (int) (now / 6 % (W - 52));
            c.fill(x + 6 + run, y + 182, x + 46 + run, y + 184, 0xFF000000 | rgb);
        }
    }

    @Override
    public void render(DrawContext c, int mouseX, int mouseY, float delta) {
        super.render(c, mouseX, mouseY, delta);
        label(c, "§lAutoRynek", x + 12, y + 9, 0xFFFFC940);
        String state = bot.isRunning() ? "● WŁĄCZONY  " + bot.listed() : "● WYŁĄCZONY";
        label(c, state, x + W - 12 - textRenderer.getWidth(state), y + 9, bot.isRunning() ? 0xFF55FF77 : 0xFFFF6666);
        label(c, textRenderer.trimToWidth(bot.status(), W - 24), x + 12, y + 170, 0xFFCCCCCC);
        if (advanced) {
            label(c, "Komenda rynku", x + 12, y + 33, 0xFFAAAAAA);
            label(c, "Fragment tytułu okna (może być pusty)", x + 12, y + 63, 0xFFAAAAAA);
            label(c, "Komenda sprzedaży", x + 12, y + 93, 0xFFAAAAAA);
            return;
        }
        label(c, "Kliknij przedmiot", x + 12, y + 36, 0xFFAAAAAA);
        label(c, "Sztuk", x + 188, y + 59, 0xFFAAAAAA);
        label(c, config.buyMode ? "Kupuj do (za 1 szt.)" : config.fixedPrice ? "Cena za 1 szt." : "Min. cena za 1 szt.", x + 188, y + 97, 0xFFAAAAAA);
        String name = edited == null ? "Nic nie wybrano"
                : edited.item.name().isEmpty() ? edited.item.id().replace("minecraft:", "") : edited.item.name();
        if (edited != null) c.drawItem(icon(edited), x + 188, y + 34);
        label(c, textRenderer.trimToWidth(name, 120), x + 208, y + 38, 0xFFFFFFFF);
        if (config.buyMode) {
            for (int i = 0; i < Math.min(4, config.targets.size()); i++) {
                ModConfig.Target t = config.targets.get(i);
                int sx = x + 106 + i * 18;
                c.fill(sx, y + 142, sx + 17, y + 159, t == edited ? 0xFF2FBF55 : 0xFF2A2F3A);
                c.drawItem(icon(t), sx, y + 142);
            }
            int over = pickedAt(mouseX, mouseY);
            if (over >= 0) {
                ModConfig.Target t = config.targets.get(over);
                c.drawTooltip(textRenderer, Text.literal((t.item.name().isEmpty() ? t.item.id() : t.item.name())
                        + " | kupuj do: " + t.maxBuyPrice + " | prawy: usuń"), mouseX, mouseY);
            }
        }
        if (client.player == null) return;
        for (int s = 0; s < 36; s++) {
            ItemStack stack = client.player.getInventory().getStack(s);
            ModConfig.Target t = stack.isEmpty() ? null : targetFor(stack);
            int color = t == null ? 0xFF2A2F3A : t == edited ? 0xFF2FBF55 : 0xFF2F6FD0;
            c.fill(slotX(s), slotY(s), slotX(s) + 17, slotY(s) + 17, color);
            if (!stack.isEmpty()) {
                c.drawItem(stack, slotX(s), slotY(s));
                c.drawStackOverlay(textRenderer, stack, slotX(s), slotY(s));
            }
        }
        if (!config.buyMode) {
        c.drawItem(new ItemStack(Items.SHULKER_BOX), x + 138, y + 142);
        c.fill(x + 156, y + 145, x + 180, y + 155, config.shulkers ? 0xFF2FBF55 : 0xFF555B66);
        int knob = config.shulkers ? x + 169 : x + 157;
        c.fill(knob, y + 144, knob + 10, y + 156, 0xFFFFFFFF);
        if (mouseX >= x + 137 && mouseX < x + 180 && mouseY >= y + 140 && mouseY < y + 160) {
            c.drawTooltip(textRenderer, Text.literal("Pobieranie z shulkerów (w powietrzu): "
                    + (config.shulkers ? "WŁ" : "WYŁ")), mouseX, mouseY);
        }
        }
        if (config.buyMode) label(c, "Limit (0=∞)", x + 260, y + 59, 0xFFAAAAAA);
        int hover = slotAt(mouseX, mouseY);
        if (hover >= 0) c.fill(slotX(hover), slotY(hover), slotX(hover) + 17, slotY(hover) + 17, 0x50FFFFFF);
        if (hover >= 0 && !client.player.getInventory().getStack(hover).isEmpty()) {
            c.drawItemTooltip(textRenderer, client.player.getInventory().getStack(hover), mouseX, mouseY);
        }
    }

    @Override
    public void close() {
        apply();
        super.close();
    }

    @Override
    public boolean shouldPause() {
        return false;
    }
}
