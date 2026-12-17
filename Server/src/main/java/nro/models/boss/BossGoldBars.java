package nro.models.boss;

import static nro.models.boss.BossFactory.*;
import java.math.BigDecimal;
import java.util.Properties;
import java.util.concurrent.ThreadLocalRandom;
import java.util.random.RandomGenerator;
import nro.consts.ConstItem;
import nro.consts.ConstMap;
import nro.models.player.Pet;
import nro.models.player.Player;
import nro.server.ServerNotify;

public final class BossGoldBars {
    private static final String PREFIX = "boss.goldbar.";
    private static final int EVENT = 7;
    private static volatile BossGoldBars active;
    private final Rule[] tiers = new Rule[8];
    private final Rule[] prizes;

    record Rule(int chance, int min, int max) {
        static Rule parse(String text, boolean prize) {
            String[] parts = text.split(",", -1);
            if (parts.length != (prize ? 2 : 3)) throw new IllegalArgumentException(text);
            int chance = new BigDecimal(parts[0].trim()).movePointRight(2).intValueExact();
            int min = Integer.parseInt(parts[1].trim());
            int max = prize ? min : Integer.parseInt(parts[2].trim());
            if (chance < 0 || chance > 10000 || min < 1 || max < min || max > 99999)
                throw new IllegalArgumentException(text);
            return new Rule(chance, min, max);
        }
    }

    private static boolean enabled(Properties p, String key) {
        String value = p.getProperty(PREFIX + key, "true").trim();
        if ("false".equalsIgnoreCase(value)) return false;
        if ("true".equalsIgnoreCase(value)) return true;
        throw new IllegalArgumentException(key);
    }

    public static void configure(Properties p) {
        BossRuby.configure(p);
        try {
            active = enabled(p, "enabled") ? new BossGoldBars(p) : null;
        } catch (IllegalArgumentException | ArithmeticException ex) {
            active = null;
            System.err.println("Boss gold bars disabled: invalid boss.goldbar settings: " + ex.getMessage());
        }
    }

    BossGoldBars(Properties p) {
        String[] defaults = {"20,1,3","25,2,5","30,3,7","40,5,10","50,7,15","70,10,20","100,5,10"};
        for (int i = 1; i <= EVENT; i++) {
            String key = i == EVENT ? "event" : "tier" + i;
            tiers[i] = Rule.parse(p.getProperty(PREFIX + key, defaults[i-1]), false);
        }
        String[] amounts = {"1,30","0.5,50","0.1,100"};
        prizes = new Rule[enabled(p, "jackpot.enabled") ? amounts.length : 0];
        int total = 0;
        for (int i = 0; i < prizes.length; i++) {
            prizes[i] = Rule.parse(p.getProperty(PREFIX + "jackpot." + (i+1), amounts[i]), true);
            total += prizes[i].chance;
        }
        if (total > 10000) throw new IllegalArgumentException("Jackpot > 100%");
    }

    static int tier(int id) {
        return switch (id) {
            case KUKU, RAMBO, MAP_DAU_DINH -> 1;
            case SO1, SO2, SO3, SO4, TIEU_DOI_TRUONG,
                 SO1NAMEK, SO2NAMEK, SO3NAMEK, SO4NAMEK, TIEU_DOI_TRUONGNAMEK -> 2;
            case FIDE_DAI_CA_3, XEN_BO_HUNG_HOAN_THIEN, XEN_BO_HUNG, SIEU_BO_HUNG -> 3;
            case SUPER_BROLY, COOLER2, CHILL2 -> 4;
            case SUPERBLACKGOKU, SUPER_BROLY_RED, XEN_MAX, FIDEGOLD -> 5;
            case BILL, WHIS, THIENSU -> 6;
            case BERUSHALLOWEEN, SANTA_CLAUS, HOA_HONG, QILIN, ONG_GIA_NOEL -> EVENT;
            default -> 0;
        };
    }

    record Award(int regular, int jackpot) {}

    Award roll(int tier, RandomGenerator rng) {
        if (tier == 0) return new Award(0, 0);
        Rule rule = tiers[tier];
        int bars = rng.nextInt(10000) < rule.chance ? rng.nextInt(rule.min, rule.max + 1) : 0;
        if (tier != EVENT && prizes.length > 0) {
            int ticket = rng.nextInt(10000);
            for (Rule prize : prizes) {
                ticket -= prize.chance;
                if (ticket < 0) return new Award(bars, prize.min);
            }
        }
        return new Award(bars, 0);
    }

    static int rollGoldExpansion(int level, RandomGenerator rng) {
        if (level == EVENT) return rng.nextInt(100) < 15 ? rng.nextInt(1, 6) : 0;
        if (level >= 4 && level <= 6) return rng.nextInt(100) < 5 ? rng.nextInt(1, 4) : 0;
        return 0;
    }

    static void drop(Boss boss, Player attacker) {
        BossGoldBars settings = active;
        Player owner = attacker instanceof Pet pet ? pet.master : attacker;
        if (owner == null || !owner.isPl() || boss.zone == null
                || boss.zone.map.isMapOffline || boss.zone.map.type != ConstMap.MAP_NORMAL) return;
        int level = boss instanceof nro.models.boss.event.EscortedBoss ? EVENT
                : tier(boss.typeBosses == null ? (int) boss.id : boss.bossType);
        // Independent of gold-bar settings, including the enabled switch.
        int bags = rollGoldExpansion(level, ThreadLocalRandom.current());
        if (bags > 0) boss.dropItemReward(ConstItem.MO_RONG_TUI_VANG, (int) owner.id, bags);
        if (settings == null) return;
        Award award = settings.roll(level, ThreadLocalRandom.current());
        if (award.regular > 0) boss.dropItemReward(ConstItem.THOI_VANG, (int) owner.id, award.regular);
        if (award.jackpot > 0) {
            boss.dropItemReward(ConstItem.THOI_VANG, (int) owner.id, award.jackpot);
            ServerNotify.gI().notify("Jackpot! " + owner.name + " vừa hạ " + boss.name
                    + " và làm rơi thêm " + award.jackpot + " thỏi vàng!");
        }
    }
}
