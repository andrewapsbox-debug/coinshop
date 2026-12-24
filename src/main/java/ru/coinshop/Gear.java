package ru.coinshop;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.Enchantments;

/** Уникальное снаряжение из магазина. */
final class Gear {
    private static final String MARK = "coinshop_fire";

    record Offer(Item item, String name, long price) {}

    static final Map<String, Offer> SHOP = new LinkedHashMap<>();
    static {
        SHOP.put("шлем", new Offer(Items.NETHERITE_HELMET, "Шлем Пепла", 150_000));
        SHOP.put("нагрудник", new Offer(Items.NETHERITE_CHESTPLATE, "Нагрудник Пепла", 250_000));
        SHOP.put("поножи", new Offer(Items.NETHERITE_LEGGINGS, "Поножи Пепла", 200_000));
        SHOP.put("ботинки", new Offer(Items.NETHERITE_BOOTS, "Ботинки Пепла", 150_000));
        SHOP.put("меч", new Offer(Items.NETHERITE_SWORD, "Клинок Пепла", 200_000));
    }

    static ItemStack create(MinecraftServer server, Offer offer) {
        ItemStack stack = new ItemStack(offer.item());
        stack.set(DataComponents.CUSTOM_NAME, Component.literal("§6" + offer.name()));
        boolean sword = offer.item() == Items.NETHERITE_SWORD;
        stack.set(DataComponents.LORE, new ItemLore(List.of(Component.literal(
                sword ? "§cПоджигает того, кого вы бьёте" : "§cКто ударит владельца, тот загорится"))));
        if (sword) {
            enchant(server, stack, Enchantments.FIRE_ASPECT, 2);
            enchant(server, stack, Enchantments.SHARPNESS, 5);
        } else {
            CompoundTag tag = new CompoundTag();
            tag.putBoolean(MARK, true);
            stack.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
            enchant(server, stack, Enchantments.THORNS, 3);
            enchant(server, stack, Enchantments.PROTECTION, 4);
        }
        enchant(server, stack, Enchantments.UNBREAKING, 3);
        return stack;
    }

    static boolean isFireArmor(ItemStack stack) {
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        return data != null && data.copyTag().contains(MARK);
    }

    private static void enchant(MinecraftServer server, ItemStack stack, ResourceKey<Enchantment> key, int level) {
        stack.enchant(server.registryAccess().lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(key), level);
    }
}
