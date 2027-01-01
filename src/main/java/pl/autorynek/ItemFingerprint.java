package pl.autorynek;

import it.unimi.dsi.fastutil.objects.Object2IntMap;
import net.minecraft.component.ComponentType;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.ItemEnchantmentsComponent;
import net.minecraft.component.type.LoreComponent;
import net.minecraft.component.type.PotionContentsComponent;
import net.minecraft.item.ItemStack;
import net.minecraft.registry.Registries;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.text.Text;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/** Zapisywalny "odcisk" przedmiotu zbudowany z DataComponentTypes. */
public record ItemFingerprint(String id, String name, List<String> lore, List<String> enchants, String model) {

    public static String clean(String s) {
        return s.replaceAll("§.", "").trim();
    }

    public static List<String> loreOf(ItemStack stack) {
        LoreComponent lore = stack.get(DataComponentTypes.LORE);
        List<String> out = new ArrayList<>();
        if (lore != null) {
            for (Text line : lore.lines()) {
                String s = clean(line.getString());
                if (!s.isEmpty()) out.add(s);
            }
        }
        return out;
    }

    public static ItemFingerprint of(ItemStack stack) {
        Text custom = stack.get(DataComponentTypes.CUSTOM_NAME);
        List<String> ench = new ArrayList<>();
        addEnchants(ench, stack, DataComponentTypes.ENCHANTMENTS);
        addEnchants(ench, stack, DataComponentTypes.STORED_ENCHANTMENTS);
        Collections.sort(ench);

        StringBuilder model = new StringBuilder();
        model.append(Objects.toString(stack.get(DataComponentTypes.ITEM_MODEL), ""));
        model.append('|').append(Objects.toString(stack.get(DataComponentTypes.CUSTOM_MODEL_DATA), ""));
        PotionContentsComponent potion = stack.get(DataComponentTypes.POTION_CONTENTS);
        if (potion != null) {
            model.append('|').append(potion.potion().map(RegistryEntry::getIdAsString).orElse(""));
            model.append('|').append(potion.customColor().map(String::valueOf).orElse(""));
        }
        return new ItemFingerprint(
                Registries.ITEM.getId(stack.getItem()).toString(),
                custom == null ? "" : clean(custom.getString()),
                loreOf(stack), ench, model.toString());
    }

    private static void addEnchants(List<String> out, ItemStack stack,
                                    ComponentType<ItemEnchantmentsComponent> type) {
        ItemEnchantmentsComponent comp = stack.get(type);
        if (comp == null) return;
        for (Object2IntMap.Entry<RegistryEntry<net.minecraft.enchantment.Enchantment>> e : comp.getEnchantmentEntries()) {
            out.add(e.getKey().getIdAsString() + ":" + e.getIntValue());
        }
    }

    /** Dokładne dopasowanie w ekwipunku. */
    public boolean matchesExact(ItemStack stack) {
        if (stack.isEmpty()) return false;
        ItemFingerprint o = of(stack);
        // linie z ceną itp. serwer potrafi dopisywać i usuwać, więc je pomijamy
        return id.equals(o.id) && name.equals(o.name) && enchants.equals(o.enchants)
                && model.equals(o.model) && stable(lore).equals(stable(o.lore));
    }

    private static List<String> stable(List<String> lines) {
        return lines.stream().filter(l -> !PriceParser.norm(l)
                .matches(".*(cena|koszt|kwota|sprzeda|wystawi|wygasa|czas|kliknij|\\$|zł).*")).toList();
    }

    /** Na rynku serwer dopisuje linie lore, więc oryginalne muszą wystąpić w tej samej kolejności. */
    public boolean matchesMarket(ItemStack stack) {
        if (stack.isEmpty()) return false;
        ItemFingerprint o = of(stack);
        if (!id.equals(o.id) || !name.equals(o.name) || !enchants.equals(o.enchants) || !model.equals(o.model)) {
            return false;
        }
        int i = 0;
        for (String line : o.lore) {
            if (i < lore.size() && lore.get(i).equals(line)) i++;
        }
        return i == lore.size();
    }
}
