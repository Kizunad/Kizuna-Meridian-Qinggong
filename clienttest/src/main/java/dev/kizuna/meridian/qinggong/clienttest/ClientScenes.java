package dev.kizuna.meridian.qinggong.clienttest;

/** 客户端连拍的场景挑选：-PclienttestScene=wall、arts、aerial、codex 或 flow 只跑那一段，不写跑全部。 */
final class ClientScenes {
    static final String WALL = "wall";
    static final String ARTS = "arts";
    static final String AERIAL = "aerial";
    static final String CODEX = "codex";
    static final String FLOW = "flow";
    private static final String PROPERTY = "meridian.qinggong.clienttest.scene";
    private static final String ALL = "all";

    private ClientScenes() { }

    /** 这一段这次要不要跑。 */
    static boolean selected(String scene) {
        String chosen = System.getProperty(PROPERTY, ALL);
        return ALL.equals(chosen) || scene.equals(chosen);
    }
}
