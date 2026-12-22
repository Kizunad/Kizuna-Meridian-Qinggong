package dev.kizuna.meridian.qinggong.flow;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** 连贯移动的数：滑铲起手不比跑慢、只减不增、压着头不停；身体强弱改快慢；伤得重、背得重、没体力就做不出；沿该抓才抓。 */
public class FlowRulesTest {
    private static final double SPRINT = 0.28;
    private static final FlowConfig CONFIG = FlowConfig.parse(FlowConfig.DEFAULT_TEXT);
    private static final FlowFitness PLAIN = FlowFitness.NEUTRAL;
    private static final FlowFitness STRONG = body(1.5, 1.5, 1.5);
    private static final FlowFitness WEAK = body(0.5, 0.5, 0.5);

    private static FlowFitness body(double burst, double endurance, double arm) {
        return FlowFitness.of(CONFIG, burst, endurance, arm, false, 1, 1);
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
        FlowFitness legless = body(0.29, 1, 1);
        assertTrue(!legless.slide() && legless.ledge() && legless.legBurst() == CONFIG.body().minimum());
        FlowFitness armless = body(1, 1, 0.29);
        assertTrue(armless.slide() && !armless.ledge());
        assertTrue(body(0.31, 0.31, 0.31).slide() && body(0.31, 0.31, 0.31).ledge());
        FlowFitness loaded = FlowFitness.of(CONFIG, 1, 1, 1, true, 1, 2);
        assertTrue(loaded.slide() && !loaded.ledge());
        // 剩 2%：滑得动、翻不动；背着双倍负重滑也不够。
        FlowFitness tired = FlowFitness.of(CONFIG, 1, 1, 1, false, 0.02, 1);
        assertTrue(tired.slide() && !tired.ledge());
        assertFalse(FlowFitness.of(CONFIG, 1, 1, 1, false, 0.02, 2).slide());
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
    public void brokenConfigIsRefused() {
        assertThrows(IllegalStateException.class, () -> FlowConfig.parse(FlowConfig.DEFAULT_TEXT.replace("lift = 0.3", "")));
        assertThrows(IllegalStateException.class,
                () -> FlowConfig.parse(FlowConfig.DEFAULT_TEXT.replace("keep = 0.975", "keep = 1.2")));
        // 写成整数也认。
        assertEquals(3, FlowConfig.parse(FlowConfig.DEFAULT_TEXT.replace("fall = 3.0", "fall = 3")).ledge().fall(), 0);
    }
}
