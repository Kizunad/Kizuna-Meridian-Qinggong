package dev.kizuna.meridian.qinggong.flow;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import dev.kizuna.meridian.qinggong.ConfigFile;
import org.junit.Test;

/** 连贯移动的数：滑铲起手不比跑慢、只减不增、压着头不停；身体强弱改快慢；伤得重、背得重、没体力就做不出；沿该抓才抓。 */
public class FlowRulesTest {
    private static final double SPRINT = 0.28;
    private static final FlowConfig CONFIG = FlowConfig.parse(FlowConfig.DEFAULT_TEXT);
    private static final FlowFitness PLAIN = FlowFitness.NEUTRAL;
    private static final FlowFitness STRONG = body(1.5, 1.5, 1.5, 1.5);
    private static final FlowFitness WEAK = body(0.5, 0.5, 0.5, 0.5);

    private static FlowFitness body(double strength, double burst, double endurance, double arm) {
        return FlowFitness.of(CONFIG, strength, burst, endurance, arm, false, 1, 1);
    }

    @Test
    public void slideKeepsRunningSpeedThenDecays() {
        for (FlowFitness body : new FlowFitness[] {WEAK, PLAIN, STRONG}) {
            double before = FlowRules.slide(CONFIG, body, SPRINT, 0, false);
            assertTrue("起手比跑慢：" + body, before >= SPRINT);
            for (int tick = 1; tick <= FlowRules.slideTicks(CONFIG, body); tick++) {
                double now = FlowRules.slide(CONFIG, body, SPRINT, tick, false);
                assertTrue(now < before);
                before = now;
            }
            assertTrue("滑完还要接得上跑：" + body, before >= CONFIG.slide().stop());
        }
    }

    @Test
    public void strongerLegsSlideFasterAndFarther() {
        assertTrue(distance(WEAK) < distance(PLAIN) && distance(PLAIN) < distance(STRONG));
        assertTrue(FlowRules.slide(CONFIG, WEAK, SPRINT, 0, false) < FlowRules.slide(CONFIG, STRONG, SPRINT, 0, false));
    }

    private static double distance(FlowFitness body) {
        double sum = 0;
        for (int tick = 0; !FlowRules.slideOver(CONFIG, body, FlowRules.slide(CONFIG, body, SPRINT, tick, false), tick,
                false); tick++) {
            sum += FlowRules.slide(CONFIG, body, SPRINT, tick, false);
        }
        return sum;
    }

    @Test
    public void slideNeverStopsUnderCover() {
        assertEquals(CONFIG.slide().covered(), FlowRules.slide(CONFIG, WEAK, SPRINT, 200, true), 1e-9);
        assertFalse(FlowRules.slideOver(CONFIG, WEAK, 0, 200, true));
        assertTrue(FlowRules.slideOver(CONFIG, PLAIN, SPRINT, CONFIG.slide().ticks(), false));
    }

    @Test
    public void strongerArmsClimbFaster() {
        assertTrue(FlowRules.ledgeTicks(CONFIG, STRONG) < FlowRules.ledgeTicks(CONFIG, WEAK));
        assertEquals(CONFIG.ledge().lift(), FlowRules.lift(CONFIG, PLAIN), 1e-9);
    }

    @Test
    public void climbClipMeetsTheLedge() {
        assertEquals("从最低处抓，整段播", 0, FlowRules.climbSkip(CONFIG, PLAIN, 1.6), 1e-9);
        for (FlowFitness body : new FlowFitness[] {WEAK, PLAIN, STRONG}) {
            double rate = FlowRules.climbRate(CONFIG, body);
            assertTrue("动画仓只收 (0,1]：" + rate, rate > 0 && rate <= 1);
            for (double above : new double[] {0.3, 0.75, 1.4}) {
                double ticks = above / FlowRules.lift(CONFIG, body);
                assertEquals("升到沿时剪辑正好踩上沿", FlowRules.CLIP_TOP,
                        FlowRules.climbSkip(CONFIG, body, above) + ticks * rate, 1e-9);
            }
        }
    }

    @Test
    public void woundsLoadAndFatigueForbid() {
        // 倍数夹到下限以后看不出伤得多重，门槛要拿原值比。
        FlowFitness legless = body(1, 0.29, 1, 1);
        assertTrue(!legless.slide() && !legless.slideJump() && !legless.wallUp() && !legless.roll() && legless.ledge() && legless.legBurst() == CONFIG.body().minimum());
        FlowFitness armless = body(1, 1, 1, 0.29);
        assertTrue(armless.slide() && armless.slideJump() && armless.wallUp() && armless.roll() && !armless.ledge());
        assertFalse(body(0.29, 1, 1, 1).wallUp());
        assertTrue(body(0.31, 0.31, 0.31, 0.31).slide() && body(0.31, 0.31, 0.31, 0.31).ledge());
        FlowFitness loaded = FlowFitness.of(CONFIG, 1, 1, 1, 1, true, 1, 2);
        assertTrue(loaded.slide() && loaded.slideJump() && loaded.roll() && !loaded.wallUp() && !loaded.ledge());
        // 剩 2%：滑得动、翻不动；背着双倍负重滑也不够。
        FlowFitness tired = FlowFitness.of(CONFIG, 1, 1, 1, 1, false, 0.02, 1);
        assertTrue(tired.slide() && !tired.ledge());
        assertFalse(FlowFitness.of(CONFIG, 1, 1, 1, 1, false, 0.02, 2).slide());
    }

    @Test
    public void grabsOnlyWhatAJumpCannotReach() {
        assertTrue("两格墙", FlowRules.grabs(CONFIG, 1.5, 2, false, 0));
        assertFalse("一格高的台阶原版自己跳得上", FlowRules.grabs(CONFIG, 0.9, 1, false, 0));
        assertFalse("够不着", FlowRules.grabs(CONFIG, 1.7, 3, false, 0));
        assertTrue("跳沟差一点，往下掉时抓住", FlowRules.grabs(CONFIG, 0.8, 0, true, 1.5));
        assertFalse("掉得太远", FlowRules.grabs(CONFIG, 0.8, 0, true, 3.1));
    }

    @Test
    public void handoffKeepsSprintAndCapsJump() {
        // 不跳：下一步还是跑速；按着跳：不超过配置的上限。
        assertEquals(SPRINT, FlowRules.handoff(CONFIG, SPRINT) + FlowRules.VANILLA_SPRINT_STEP, 0.01);
        for (double speed : new double[] {SPRINT, 0.4, 0.7}) {
            assertTrue(FlowRules.handoff(CONFIG, speed) + FlowRules.VANILLA_SPRINT_STEP + FlowRules.VANILLA_JUMP_PUSH
                    <= CONFIG.handoffPeak() + 1e-9);
        }
    }

    @Test
    public void slideJumpNeverLosesSpeed() {
        for (FlowFitness body : new FlowFitness[] {WEAK, PLAIN, STRONG}) {
            double now = FlowRules.slide(CONFIG, body, SPRINT, 10, false);
            double launch = FlowRules.launch(CONFIG, body, now, SPRINT);
            assertTrue(launch >= now && launch >= SPRINT);
            assertTrue("比原版跳得还低", FlowRules.launchLift(CONFIG, body, false, 0.333) >= 0.333);
        }
        assertTrue(FlowRules.launchLift(CONFIG, WEAK, true, 0) < FlowRules.launchLift(CONFIG, STRONG, true, 0));
        assertTrue(FlowRules.launch(CONFIG, WEAK, 0, SPRINT) < FlowRules.launch(CONFIG, STRONG, 0, SPRINT));
    }

    @Test
    public void strongerLegsRunHigherUpTheWall() {
        assertTrue(height(WEAK) < height(PLAIN) && height(PLAIN) < height(STRONG));
        assertEquals("寻常人上墙约三格", 2.9, height(PLAIN), 0.2);
    }

    private static double height(FlowFitness body) {
        double sum = 0;
        for (int tick = 0; tick < CONFIG.wallUp().ticks(); tick++) {
            sum += Math.max(0, FlowRules.wallLift(CONFIG, body, 0, tick));
        }
        return sum;
    }

    @Test
    public void rollForgivesMoreWithBetterLegs() {
        assertEquals(CONFIG.roll().forgives(), FlowRules.forgiven(CONFIG, PLAIN), 1e-9);
        assertTrue(FlowRules.forgiven(CONFIG, WEAK) < FlowRules.forgiven(CONFIG, body(1.5, 1, 0.5, 1)));
    }

    @Test
    public void brokenConfigIsRefused() {
        assertThrows(IllegalStateException.class, () -> FlowConfig.parse(FlowConfig.DEFAULT_TEXT.replace("lift = 0.3", "")));
        assertThrows(IllegalStateException.class,
                () -> FlowConfig.parse(FlowConfig.DEFAULT_TEXT.replace("keep = 0.975", "keep = 1.2")));
        // 写成整数也认。
        assertEquals(3, FlowConfig.parse(FlowConfig.DEFAULT_TEXT.replace("fall = 3.0", "fall = 3")).ledge().fall(), 0);
    }

    /** 第一段写出的旧文件没有后三节：补上默认值，玩家改过的值和注释留着。 */
    @Test
    public void oldConfigGainsMissingSections() {
        String old = FlowConfig.DEFAULT_TEXT.replaceAll("(?s)# 滑铲起跳：.*?(?=# 攀沿翻上)", "")
                .replaceAll("(?s)# 落地前滚：.*", "").replace("boost = 1.45", "boost = 1.6 # 我改的");
        assertThrows(IllegalStateException.class, () -> FlowConfig.parse(old));
        String full = complete(old);
        FlowConfig config = FlowConfig.parse(full);
        assertEquals(1.6, config.slide().boost(), 0);
        assertTrue(full.contains("boost = 1.6 # 我改的"));
        assertEquals(CONFIG.slideJump(), config.slideJump());
        assertEquals(CONFIG.wallUp(), config.wallUp());
        assertEquals(CONFIG.roll(), config.roll());
        assertEquals(CONFIG.ledge(), config.ledge());
        assertEquals(full, complete(full));
    }

    /** 缺单个键就补进它自己那一节：lift 三节都有，不能串。 */
    @Test
    public void missingKeysLandInTheirOwnSection() {
        String old = FlowConfig.DEFAULT_TEXT.replace("lift = 0.36\n", "").replace("handoff_peak = 0.485\n", "")
                .replace("lift = 0.3\n", "lift = 0.25\n");
        FlowConfig config = FlowConfig.parse(complete(old));
        assertEquals(CONFIG.wallUp(), config.wallUp());
        assertEquals(CONFIG.slideJump(), config.slideJump());
        assertEquals(0.25, config.ledge().lift(), 0);
        assertEquals(CONFIG.handoffPeak(), config.handoffPeak(), 0);
        assertEquals(CONFIG.roll(), FlowConfig.parse(complete("")).roll());
    }

    /** 不缺键的文件一字不动；写错的值照旧报错，不拿默认值盖掉。 */
    @Test
    public void completingNeverHidesMistakes() {
        assertEquals(FlowConfig.DEFAULT_TEXT, complete(FlowConfig.DEFAULT_TEXT));
        String wrong = FlowConfig.DEFAULT_TEXT.replace("reach = 1.6", "reach = \"高\"").replace("lift = 0.36\n", "");
        assertThrows(IllegalStateException.class, () -> FlowConfig.parse(complete(wrong)));
        String broken = FlowConfig.DEFAULT_TEXT + "[slide\n";
        assertEquals(broken, complete(broken));
    }

    private static String complete(String text) {
        return ConfigFile.complete(text, FlowConfig.DEFAULT_TEXT);
    }
}
