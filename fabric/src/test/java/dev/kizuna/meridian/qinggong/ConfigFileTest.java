package dev.kizuna.meridian.qinggong;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

public class ConfigFileTest {
    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    private static QinggongConfig load(Path file) throws IOException {
        return ConfigFile.load(file, QinggongConfig.DEFAULT_TEXT, QinggongConfig::parse);
    }

    /** 没有文件就写出默认的。 */
    @Test
    public void missingFileIsWritten() throws IOException {
        Path file = folder.getRoot().toPath().resolve("new.toml");
        assertEquals(QinggongConfig.parse(QinggongConfig.DEFAULT_TEXT), load(file));
        assertEquals(QinggongConfig.DEFAULT_TEXT, Files.readString(file));
    }

    /** 旧文件缺键：补好的内容真写回磁盘，玩家改过的值和注释留着，再读一次不再变。 */
    @Test
    public void missingKeysAreWrittenBack() throws IOException {
        Path file = folder.getRoot().toPath().resolve("old.toml");
        String old = QinggongConfig.DEFAULT_TEXT.replace("hang_seconds = 5.0\n", "")
                .replace("arm_tissue_tag = \"human:arm_muscle\"\n", "")
                .replace("climb_speed = 0.08", "climb_speed = 0.1 # 我改的");
        Files.writeString(file, old);
        QinggongConfig config = load(file);
        String written = Files.readString(file);
        assertEquals(config, QinggongConfig.parse(written));
        assertEquals(0.1, config.climbSpeed(), 0);
        assertEquals(5, config.hangSeconds(), 0);
        assertEquals("human:arm_muscle", config.armTag());
        assertTrue(written.contains("climb_speed = 0.1 # 我改的"));
        assertEquals(config, load(file));
        assertEquals(written, Files.readString(file));
    }

    /** 值写错了：报错，缺的键也不补，文件一字不动。 */
    @Test
    public void wrongValuesLeaveTheFileAlone() throws IOException {
        Path file = folder.getRoot().toPath().resolve("wrong.toml");
        String wrong = QinggongConfig.DEFAULT_TEXT.replace("hang_seconds = 5.0\n", "")
                .replace("climb_speed = 0.08", "climb_speed = -1.0");
        Files.writeString(file, wrong);
        assertThrows(IllegalStateException.class, () -> load(file));
        assertEquals(wrong, Files.readString(file));
    }
}
