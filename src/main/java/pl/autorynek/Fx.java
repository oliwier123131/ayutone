package pl.autorynek;

import net.minecraft.client.gui.DrawContext;

/** Efekty panelu: poświata, gradient, iskry i połysk. */
public final class Fx {
    public static void panel(DrawContext c, int x, int y, int w, int h, int rgb, long opened) {
        long now = System.currentTimeMillis();
        double pulse = (Math.sin(now / 350.0) + 1) / 2;
        int grow = (int) Math.max(0, 16 - (now - opened) / 12);
        for (int i = 7; i >= 1; i--) {
            int alpha = (int) ((45 + 80 * pulse) / i);
            c.fill(x - i - grow, y - i - grow, x + w + i + grow, y + h + i + grow, alpha << 24 | rgb);
        }
        c.fill(x - 1, y - 1, x + w + 1, y + h + 1, 0xFF000000 | rgb);
        c.fillGradient(x, y, x + w, y + h, 0xFF1C2130, 0xFF0B0C10);
        c.fillGradient(x, y, x + w, y + 26, 0x70000000 | rgb, 0x10000000 | rgb);
        for (int i = 0; i < 36; i++) {
            int px = x + 2 + (i * 97) % (w - 4);
            int py = y + h - 3 - (int) ((now / (25 + i % 7 * 9) + i * 53L) % (h - 6));
            int alpha = 40 + (int) (120 * (Math.sin(now / 200.0 + i) + 1) / 2);
            int size = i % 5 == 0 ? 2 : 1;
            c.fill(px, py, px + size, py + size, alpha << 24 | rgb);
        }
        int shine = x + (int) (now / 5 % (w + 120)) - 60;
        for (int i = 0; i < 20; i++) {
            int sx = shine + i * 2;
            if (sx >= x && sx < x + w - 2) c.fill(sx, y, sx + 2, y + 26, (20 - Math.abs(i - 10)) << 24 | 0xFFFFFF);
        }
    }
}
