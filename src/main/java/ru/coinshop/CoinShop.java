package ru.coinshop;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.message.v1.ServerMessageEvents;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.storage.LevelResource;

public class CoinShop implements ModInitializer {
    /** Сколько монет скупщик даёт за 1 штуку. */
    private static final Map<String, Long> PRICES = Map.of(
            "minecraft:coal", 5L,
            "minecraft:copper_ingot", 4L,
            "minecraft:iron_ingot", 15L,
            "minecraft:gold_ingot", 20L,
            "minecraft:redstone", 3L,
            "minecraft:lapis_lazuli", 4L,
            "minecraft:emerald", 25L,
            "minecraft:diamond", 100L,
            "minecraft:netherite_ingot", 1500L);

    private static final long MAX_AMOUNT = 1_000_000_000L;
    private static final long TRADE_TTL_MS = 120_000;

    /** Предложение сделки. item — точный снимок того, что продаётся. */
    private record Trade(ServerPlayer seller, ServerPlayer buyer, ItemStack item, long price, long expires) {}

    private static final Map<Integer, Trade> TRADES = new HashMap<>();
    private static int nextTradeId = 1;

    @Override
    public void onInitialize() {
        ServerLifecycleEvents.SERVER_STARTED.register(server -> {
            TRADES.clear();
            Bank.load(server.getWorldPath(LevelResource.ROOT).resolve("coinshop.json"));
        });

        ServerMessageEvents.ALLOW_CHAT_MESSAGE.register((message, player, params) -> {
            String text = message.signedContent().trim();
            if (!text.startsWith("!")) return true;
            MinecraftServer server = player.level().getServer();
            server.execute(() -> handle(server, player, text.split("\\s+")));
            return false; // команды не видны в общем чате
        });

        ServerLivingEntityEvents.AFTER_DAMAGE.register((victim, source, base, taken, blocked) -> {
            // только ближний бой: стрелы и зелья не считаются
            if (blocked || !(source.getEntity() instanceof LivingEntity attacker)
                    || source.getDirectEntity() != attacker || attacker == victim) return;
            int pieces = 0;
            for (EquipmentSlot slot : List.of(EquipmentSlot.HEAD, EquipmentSlot.CHEST,
                    EquipmentSlot.LEGS, EquipmentSlot.FEET)) {
                if (Gear.isFireArmor(victim.getItemBySlot(slot))) pieces++;
            }
            if (pieces > 0) attacker.igniteForSeconds(3 + pieces); // 4–7 секунд
        });
    }

    private static void handle(MinecraftServer server, ServerPlayer player, String[] args) {
        if (!player.isAlive()) return;
        switch (args[0].toLowerCase()) {
            case "!помощь" -> {
                say(player, "§e!баланс, !цены, !продать, !продатьвсё");
                say(player, "§e!магазин, !купить <название>");
                say(player, "§e!перевод <ник> <сумма>");
                say(player, "§e!предложить <ник> <цена> (предмет в руке)");
                say(player, "§e!принять <№>, !отклонить <№>, !отмена <№>");
            }
            case "!баланс" -> say(player, "§aБаланс: " + Bank.get(player.getUUID()));
            case "!цены" -> PRICES.forEach((id, price) -> say(player, id.substring(10) + " — " + price));
            case "!продать" -> sell(player, false);
            case "!продатьвсё", "!продатьвсе" -> sell(player, true);
            case "!магазин" -> Gear.SHOP.forEach((key, o) ->
                    say(player, "§6" + key + "§r: " + o.name() + " — " + o.price()));
            case "!купить" -> buy(server, player, args);
            case "!перевод" -> pay(server, player, args);
            case "!предложить" -> offer(server, player, args);
            case "!принять" -> accept(player, args);
            case "!отклонить" -> close(player, args, false);
            case "!отмена" -> close(player, args, true);
            default -> say(player, "§cНеизвестная команда. Напишите !помощь");
        }
    }

    private static void sell(ServerPlayer player, boolean all) {
        ItemStack held = player.getMainHandItem();
        String id = BuiltInRegistries.ITEM.getKey(held.getItem()).toString();
        Long price = PRICES.get(id);
        if (held.isEmpty() || price == null) {
            say(player, "§cСкупщик это не берёт. Список: !цены");
            return;
        }
        // переименованные и изменённые предметы не скупаем, чтобы не продать ценное случайно
        ItemStack plain = new ItemStack(held.getItem());
        if (!ItemStack.isSameItemSameComponents(held, plain)) {
            say(player, "§cПредмет изменён, скупщик его не берёт");
            return;
        }
        int count = all ? count(player, plain) : held.getCount();
        if (all) remove(player, plain, count);
        else held.shrink(count);
        Bank.add(player.getUUID(), price * count);
        say(player, "§aПродано " + count + " шт. за " + price * count
                + ". Баланс: " + Bank.get(player.getUUID()));
    }

    private static void buy(MinecraftServer server, ServerPlayer player, String[] args) {
        Gear.Offer offer = args.length == 2 ? Gear.SHOP.get(args[1].toLowerCase()) : null;
        if (offer == null) {
            say(player, "§cПример: !купить шлем");
        } else if (player.getInventory().getFreeSlot() < 0) {
            say(player, "§cОсвободите слот в инвентаре");
        } else if (Bank.get(player.getUUID()) < offer.price()) {
            say(player, "§cНужно " + offer.price() + ", у вас " + Bank.get(player.getUUID()));
        } else {
            ItemStack stack = Gear.create(server, offer); // сначала создаём, потом списываем
            Bank.add(player.getUUID(), -offer.price());
            player.getInventory().add(stack);
            say(player, "§aКуплено: " + offer.name());
        }
    }

    private static void pay(MinecraftServer server, ServerPlayer player, String[] args) {
        ServerPlayer target = args.length == 3 ? server.getPlayerList().getPlayerByName(args[1]) : null;
        long amount = args.length == 3 ? number(args[2]) : 0;
        if (target == null || target == player || amount <= 0) {
            say(player, "§cПример: !перевод Ник 500 (игрок должен быть в сети)");
        } else if (!Bank.transfer(player.getUUID(), target.getUUID(), amount)) {
            say(player, "§cНедостаточно монет");
        } else {
            say(player, "§aОтправлено " + amount + " игроку " + name(target));
            say(target, "§a" + name(player) + " прислал вам " + amount + " монет");
        }
    }

    private static void offer(MinecraftServer server, ServerPlayer seller, String[] args) {
        ServerPlayer buyer = args.length == 3 ? server.getPlayerList().getPlayerByName(args[1]) : null;
        long price = args.length == 3 ? number(args[2]) : 0;
        ItemStack held = seller.getMainHandItem();
        if (buyer == null || buyer == seller || price <= 0 || held.isEmpty()) {
            say(seller, "§cВозьмите предмет в руку: !предложить Ник 500");
            return;
        }
        if (held.has(DataComponents.CONTAINER) || held.has(DataComponents.BUNDLE_CONTENTS)) {
            say(seller, "§cКонтейнеры и мешки продавать нельзя: содержимое не проверить");
            return;
        }
        long now = System.currentTimeMillis();
        TRADES.values().removeIf(t -> t.expires() < now);
        // одно активное предложение на продавца
        TRADES.values().removeIf(t -> t.seller().getUUID().equals(seller.getUUID()));

        int id = nextTradeId++;
        ItemStack snapshot = held.copy();
        TRADES.put(id, new Trade(seller, buyer, snapshot, price, now + TRADE_TTL_MS));

        say(seller, "§eПредложение №" + id + " отправлено. Отмена: !отмена " + id);
        buyer.sendSystemMessage(Component.literal("§e" + name(seller) + " продаёт за " + price + ": ")
                .append(snapshot.getDisplayName()) // наведите курсор, чтобы увидеть чары
                .append(Component.literal(" x" + snapshot.getCount())));
        say(buyer, "§7Настоящий тип: " + BuiltInRegistries.ITEM.getKey(snapshot.getItem()));
        if (snapshot.isDamageableItem()) {
            say(buyer, "§7Прочность: " + (snapshot.getMaxDamage() - snapshot.getDamageValue())
                    + " из " + snapshot.getMaxDamage());
        }
        say(buyer, "§e!принять " + id + " или !отклонить " + id + " (2 минуты)");
    }

    private static void accept(ServerPlayer buyer, String[] args) {
        int id = args.length == 2 ? (int) number(args[1]) : 0;
        Trade t = TRADES.get(id);
        if (t == null || !t.buyer().getUUID().equals(buyer.getUUID())) {
            say(buyer, "§cНет такого предложения для вас");
            return;
        }
        // Все проверки заново, в момент сделки. hasDisconnected: вышел или перезашёл
        if (t.expires() < System.currentTimeMillis() || t.seller().hasDisconnected()
                || t.buyer() != buyer || !t.seller().isAlive()) {
            TRADES.remove(id);
            say(buyer, "§cПредложение больше не действует");
        } else if (count(t.seller(), t.item()) < t.item().getCount()) {
            TRADES.remove(id);
            say(buyer, "§cУ продавца больше нет этого предмета в таком виде");
        } else if (buyer.getInventory().getFreeSlot() < 0) {
            say(buyer, "§cОсвободите слот в инвентаре");
        } else if (!Bank.transfer(buyer.getUUID(), t.seller().getUUID(), t.price())) {
            say(buyer, "§cНедостаточно монет");
        } else {
            // Всё происходит в одном тике: вмешаться между деньгами и предметом нельзя
            TRADES.remove(id);
            remove(t.seller(), t.item(), t.item().getCount());
            buyer.getInventory().add(t.item().copy());
            say(buyer, "§aСделка №" + id + " завершена");
            say(t.seller(), "§a" + name(buyer) + " купил ваш предмет за " + t.price());
        }
    }

    private static void close(ServerPlayer player, String[] args, boolean bySeller) {
        int id = args.length == 2 ? (int) number(args[1]) : 0;
        Trade t = TRADES.get(id);
        if (t == null || !(bySeller ? t.seller() : t.buyer()).getUUID().equals(player.getUUID())) {
            say(player, "§cНет такого предложения");
            return;
        }
        TRADES.remove(id);
        say(t.seller(), "§eПредложение №" + id + " закрыто");
        say(t.buyer(), "§eПредложение №" + id + " закрыто");
    }

    private static int count(ServerPlayer player, ItemStack sample) {
        int total = 0;
        for (ItemStack s : player.getInventory().getNonEquipmentItems()) {
            if (ItemStack.isSameItemSameComponents(s, sample)) total += s.getCount();
        }
        return total;
    }

    private static void remove(ServerPlayer player, ItemStack sample, int amount) {
        int left = amount;
        for (ItemStack s : player.getInventory().getNonEquipmentItems()) {
            if (left > 0 && ItemStack.isSameItemSameComponents(s, sample)) {
                int take = Math.min(left, s.getCount());
                s.shrink(take);
                left -= take;
            }
        }
    }

    /** Целое положительное число, иначе 0. */
    private static long number(String s) {
        try {
            long n = Long.parseLong(s);
            return n > 0 && n <= MAX_AMOUNT ? n : 0;
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private static String name(ServerPlayer p) {
        return p.getName().getString();
    }

    private static void say(ServerPlayer player, String text) {
        player.sendSystemMessage(Component.literal(text));
    }
}
