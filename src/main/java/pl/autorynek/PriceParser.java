package pl.autorynek;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.Locale;
import java.util.OptionalLong;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class PriceParser {
    private static final String NUM =
            "(\\d{1,3}(?:[ \\u00a0\\u202f.,']\\d{3})+(?!\\d)(?:[.,]\\d{1,2})?|\\d+(?:[.,]\\d+)?)";
    private static final String SUFFIX = "(?:\\s?(tys\\.?|mln|mld|k|m|b)(?!\\p{L}))?";
    private static final Pattern NUMBER = Pattern.compile(NUM + SUFFIX);
    private static final Pattern CURRENCY = Pattern.compile(
            "(?:\\$\\s?" + NUM + SUFFIX + ")|(?:" + NUM + SUFFIX + "\\s?(?:\\$|zł))");
    private static final Pattern KEYWORD = Pattern.compile("(?:cena|koszt|kwota)");

    private PriceParser() {}

    private static final String SMALL = "ᴀʙᴄᴅᴇꜰɢʜɪᴊᴋʟᴍɴᴏᴘǫʀꜱᴛᴜᴠᴡʏᴢ";
    private static final String PLAIN = "abcdefghijklmnopqrstuvwyz";

    /** Zamienia "małe kapitaliki" (ᴄᴇɴᴀ) na zwykłe litery i zmniejsza litery. */
    public static String norm(String s) {
        StringBuilder out = new StringBuilder(s.toLowerCase(Locale.ROOT));
        for (int i = 0; i < out.length(); i++) {
            int k = SMALL.indexOf(out.charAt(i));
            if (k >= 0) out.setCharAt(i, PLAIN.charAt(k));
        }
        return out.toString();
    }

    /** Cena całej oferty (za cały stack). Linie należące do samego przedmiotu są pomijane. */
    public static OptionalLong totalPrice(List<String> lore, List<String> ownLines, int count) {
        OptionalLong unit = OptionalLong.empty();
        for (String raw : lore) {
            if (ownLines.contains(raw)) continue;
            String line = norm(raw);
            Matcher key = KEYWORD.matcher(line);
            if (!key.find()) continue;
            OptionalLong value = parseNumber(line.substring(key.end()));
            if (value.isEmpty()) continue;
            if (line.contains("szt")) unit = value;
            else return value;
        }
        if (unit.isPresent()) return OptionalLong.of(unit.getAsLong() * count);

        for (String raw : lore) {
            if (ownLines.contains(raw)) continue;
            Matcher m = CURRENCY.matcher(norm(raw));
            if (m.find()) {
                OptionalLong value = m.group(1) != null
                        ? convert(m.group(1), m.group(2)) : convert(m.group(3), m.group(4));
                if (value.isPresent()) {
                    return norm(raw).contains("szt")
                            ? OptionalLong.of(value.getAsLong() * count) : value;
                }
            }
        }
        return OptionalLong.empty();
    }

    public static OptionalLong parseNumber(String text) {
        Matcher m = NUMBER.matcher(norm(text));
        return m.find() ? convert(m.group(1), m.group(2)) : OptionalLong.empty();
    }

    private static OptionalLong convert(String number, String suffix) {
        String n = number.replaceAll("[ \\u00a0\\u202f']", "");
        int sep = Math.max(n.lastIndexOf('.'), n.lastIndexOf(','));
        String decimals = "";
        if (sep >= 0 && n.length() - sep - 1 <= 2) {
            decimals = n.substring(sep + 1);
            n = n.substring(0, sep);
        }
        n = n.replaceAll("[.,]", "");
        BigDecimal value = new BigDecimal(decimals.isEmpty() ? n : n + "." + decimals);
        if (suffix != null) {
            long mult = switch (suffix.replace(".", "")) {
                case "k", "tys" -> 1_000L;
                case "m", "mln" -> 1_000_000L;
                default -> 1_000_000_000L;
            };
            value = value.multiply(BigDecimal.valueOf(mult));
        }
        value = value.setScale(0, RoundingMode.DOWN);
        if (value.signum() <= 0 || value.compareTo(BigDecimal.valueOf(1_000_000_000_000L)) > 0) {
            return OptionalLong.empty();
        }
        return OptionalLong.of(value.longValue());
    }
}
