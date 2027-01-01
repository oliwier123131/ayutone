package pl.autorynek;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.item.ItemStack;
import net.minecraft.registry.Registries;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;

import java.util.ArrayList;
import java.util.List;

public class BuyScreen extends Screen {
    private static final int W = 340, H = 220;
    private final ModConfig config;
    private final SellerBot bot;
    private final List<TextFieldWidget> prices = new ArrayList<>();
    private final long opened = System.currentTimeMillis();
    private TextFieldWidget limit;
    private int x, y;

    public BuyScreen(ModConfig config, SellerBot bot) {
        super(Text.literal("AutoRynek: kupno"));
        this.config = config;
        this.bot = bot;
    }

    private int rows() {
        return Math.min(4, config.targets.size());
    }

    @Override
    protected void init() {
        x = (width - W) / 2;
        y = (height - H) / 2;
        prices.clear();
        for (int i = 0; i < rows(); i++) {
            ModConfig.Target t = config.targets.get(i);
            prices.add(field(x + 212, y + 38 + i * 32, 88, String.valueOf(t.maxBuyPrice)));
            button("§c✖", x + 308, y + 36 + i * 32, 22, () -> {
                apply();
                config.targets.remove(t);
                config.save();
                clearAndInit();
            });
        }
        limit = field(x + 86, y + 170, 40, String.valueOf(config.buyLimit));
        button("§b🔍 Wybierz z rynku", x + 10, y + 192, 130, () -> {
            close();
            Picker.start(config);
        });
        button(bot.isRunning() ? "§c■ STOP" : "§a▶ KUPUJ", x + 146, y + 192, 100, () -> {
            apply();
            if (bot.isRunning()) bot.stop(client, "przez użytkownika");
            else bot.start(client);
            close();
        });
        button("§eSprzedaż", x + 252, y + 192, 78, () -> {
            apply();
            if (bot.isRunning()) bot.stop(client, "zmiana trybu");
            config.buyMode = false;
            config.save();
            client.setScreen(new ConfigScreen(config, bot));
        });
    }

    private void button(String label, int bx, int by, int w, Runnable action) {
        addDrawableChild(ButtonWidget.builder(Text.literal(label), b -> action.run())
                .dimensions(bx, by, w, 20).build());
    }

    private TextFieldWidget field(int fx, int fy, int w, String value) {
        TextFieldWidget f = new TextFieldWidget(textRenderer, fx, fy, w, 16, Text.empty());
        f.setMaxLength(20);
        f.setText(value);
        return addDrawableChild(f);
    }

    private void apply() {
        for (int i = 0; i < prices.size() && i < config.targets.size(); i++) {
            config.targets.get(i).maxBuyPrice = PriceParser.parseNumber(prices.get(i).getText()).orElse(0);
        }
        String l = limit.getText().trim();
        config.buyLimit = l.equals("0") ? 0 : (int) Math.min(10000, PriceParser.parseNumber(l).orElse(1));
        config.save();
    }

    @Override
    public void renderBackground(DrawContext c, int mouseX, int mouseY, float delta) {
        super.renderBackground(c, mouseX, mouseY, delta);
        Fx.panel(c, x, y, W, H, 0x30C8FF, opened);
        for (int i = 0; i < rows(); i++) {
            int top = y + 30 + i * 32;
            boolean hover = mouseX >= x + 8 && mouseX < x + W - 8 && mouseY >= top && mouseY < top + 30;
            c.fill(x + 8, top, x + W - 8, top + 30, hover ? 0x6030C8FF : 0x50000000);
            c.fill(x + 8, top, x + 11, top + 30, config.targets.get(i).maxBuyPrice > 0 ? 0xFF55FF77 : 0xFF666666);
        }
    }

    @Override
    public void render(DrawContext c, int mouseX, int mouseY, float delta) {
        super.render(c, mouseX, mouseY, delta);
        c.drawTextWithShadow(textRenderer, "§l🛒 AutoKupno", x + 10, y + 9, 0xFF7FE0FF);
        c.drawTextWithShadow(textRenderer, "Kupuj do (1 szt.)", x + 212, y + 9, 0xFFCCCCCC);
        for (int i = 0; i < rows(); i++) {
            ModConfig.Target t = config.targets.get(i);
            int top = y + 30 + i * 32;
            c.drawItem(new ItemStack(Registries.ITEM.get(Identifier.of(t.item.id()))), x + 18, top + 7);
            String name = t.item.name().isEmpty() ? t.item.id().replace("minecraft:", "") : t.item.name();
            c.drawTextWithShadow(textRenderer, textRenderer.trimToWidth(name, 160), x + 42, top + 11, 0xFFFFFFFF);
        }
        if (rows() == 0) {
            c.drawTextWithShadow(textRenderer, "Kliknij „Wybierz z rynku”", x + 100, y + 80, 0xFFAAAAAA);
        }
        c.drawTextWithShadow(textRenderer, "Limit (0=∞)", x + 10, y + 174, 0xFFCCCCCC);
        c.drawTextWithShadow(textRenderer, textRenderer.trimToWidth(bot.status(), 196), x + 134, y + 174,
                bot.isRunning() ? 0xFF55FF77 : 0xFFAAAAAA);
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
