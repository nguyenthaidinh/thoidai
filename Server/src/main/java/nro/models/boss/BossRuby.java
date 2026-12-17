package nro.models.boss;

import java.util.Properties;
import java.util.concurrent.ThreadLocalRandom;
import java.util.random.RandomGenerator;
import nro.consts.ConstItem;
import nro.consts.ConstMap;
import nro.models.boss.BossGoldBars.Rule;
import nro.models.boss.event.EscortedBoss;
import nro.models.boss.mabu_war.BossMabuWar;
import nro.models.boss.mabu_war.Mabu_Tang6;
import nro.models.map.ItemMap;
import nro.models.player.Pet;
import nro.models.player.Player;
import nro.server.ServerNotify;
import nro.services.Service;

final class BossRuby {
    private static final int EVENT = 7, MABU = 8, FINAL = 9;
    private static volatile BossRuby active;
    private final Rule[] tiers = new Rule[10];
    private final Rule[] prizes;

    private static boolean enabled(Properties p, String key) {
        String value = p.getProperty("boss.ruby." + key, "true").trim();
        if ("true".equalsIgnoreCase(value)) return true;
        if ("false".equalsIgnoreCase(value)) return false;
        throw new IllegalArgumentException(key);
    }

    static void configure(Properties p) {
        try {
            active = enabled(p, "enabled") ? new BossRuby(p) : null;
        } catch (IllegalArgumentException | ArithmeticException ex) {
            active = null;
            System.err.println("Invalid boss.ruby configuration, ruby drops disabled: " + ex.getMessage());
        }
    }

    BossRuby(Properties p) {
        String[] keys = {"tier1","tier2","tier3","tier4","tier5","tier6","event","mabu","mabu_final"};
        String[] defaults = {"30,15,40","35,40,75","40,75,150","50,110,225","60,150,375",
                "80,225,525","100,75,150","50,40,110","100,225,375"};
        for (int i = 0; i < keys.length; i++) {
            tiers[i+1] = Rule.parse(p.getProperty("boss.ruby." + keys[i], defaults[i]), false);
        }
        String[] amounts = {"1,375","0.5,750","0.1,1500"};
        prizes = new Rule[enabled(p, "jackpot.enabled") ? amounts.length : 0];
        int total = 0;
        for (int i = 0; i < prizes.length; i++) {
            prizes[i] = Rule.parse(p.getProperty("boss.ruby.jackpot." + (i+1), amounts[i]), true);
            total += prizes[i].chance();
        }
        if (total > 10000) throw new IllegalArgumentException("Jackpot > 100%");
    }

    record Award(int regular, int jackpot) {}

    Award roll(int tier, RandomGenerator rng) {
        if (tier == 0) return new Award(0, 0);
        Rule rule = tiers[tier];
        int count = rng.nextInt(10000) < rule.chance() ? rng.nextInt(rule.min(), rule.max()+1) : 0;
        if (tier < EVENT && prizes.length > 0) {
            int ticket = rng.nextInt(10000);
            for (Rule prize : prizes) {
                ticket -= prize.chance();
                if (ticket < 0) return new Award(count, prize.min());
            }
        }
        return new Award(count, 0);
    }

    static void drop(Boss boss, Player attacker) {
        BossRuby settings = active;
        Player owner = attacker instanceof Pet pet ? pet.master : attacker;
        if (settings == null || owner == null || !owner.isPl() || boss.zone == null
                || boss.zone.map.isMapOffline) return;
        if (boss instanceof BossMabuWar) {
            Award award = settings.roll(boss instanceof Mabu_Tang6 ? FINAL : MABU, ThreadLocalRandom.current());
            if (award.regular > 0) {
                ItemMap item = new ItemMap(boss.zone, ConstItem.HONG_NGOC, award.regular,
                        boss.location.x, boss.zone.map.yPhysicInTop(boss.location.x, 100), owner.id);
                Service.getInstance().dropItemMap(boss.zone, item);
            }
            return;
        }
        if (boss.zone.map.type != ConstMap.MAP_NORMAL) return;
        int tier = boss instanceof EscortedBoss ? EVENT
                : BossGoldBars.tier(boss.typeBosses == null ? (int) boss.id : boss.bossType);
        Award award = settings.roll(tier, ThreadLocalRandom.current());
        if (award.regular > 0) boss.dropItemReward(ConstItem.HONG_NGOC, (int) owner.id, award.regular);
        if (award.jackpot > 0) {
            boss.dropItemReward(ConstItem.HONG_NGOC, (int) owner.id, award.jackpot);
            ServerNotify.gI().notify("Jackpot! " + owner.name + " vừa hạ " + boss.name
                    + " và làm rơi thêm " + award.jackpot + " Hồng Ngọc!");
        }
    }
}
