package dev.kizuna.meridian.qinggong;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import java.util.regex.Pattern;
import org.slf4j.LoggerFactory;
import org.tomlj.Toml;
import org.tomlj.TomlParseResult;

/** 读 TOML 配置文件：缺文件写默认，旧文件缺的键用默认值补上并写回。 */
public final class ConfigFile {
    private ConfigFile() { }

    /** 先解析通过才写回；写错了由 parse 报错，文件不动。 */
    public static <T> T load(Path file, String defaults, Function<String, T> parse) throws IOException {
        if (!Files.exists(file)) {
            Files.writeString(file, defaults);
        }
        String text = Files.readString(file);
        String full = complete(text, defaults);
        T config = parse.apply(full);
        if (!full.equals(text)) {
            Files.writeString(file, full);
            LoggerFactory.getLogger(ConfigFile.class).info("配置缺的键已用默认值补上：{}", file);
        }
        return config;
    }

    /** 把缺的键按默认值插进它那一节，缺整节就连注释接在末尾；已有的值、注释和顺序不动。有语法错误的原样返回，留给解析去报。 */
    public static String complete(String text, String defaults) {
        TomlParseResult toml = Toml.parse(text);
        if (toml.hasErrors()) {
            return text;
        }
        List<String> lines = new ArrayList<>(List.of(text.stripTrailing().split("\n", -1)));
        List<String> notes = new ArrayList<>();
        String section = "";
        boolean changed = false;
        for (String line : defaults.lines().toList()) {
            if (line.startsWith("#")) {
                notes.add(line);
                continue;
            }
            if (line.startsWith("[")) {
                section = line.substring(1, line.length() - 1);
                if (header(lines, section) < 0) {
                    lines.add("");
                    lines.addAll(notes);
                    lines.add(line);
                    changed = true;
                }
            } else if (!line.isBlank()) {
                String key = line.substring(0, line.indexOf('=')).strip();
                if (!toml.contains(section.isEmpty() ? key : section + "." + key)) {
                    notes.add(line);
                    lines.addAll(end(lines, section), notes);
                    changed = true;
                }
            }
            notes.clear();
        }
        return changed ? String.join("\n", lines) + "\n" : text;
    }

    /** 这一节的标题在第几行；没有就是 -1。 */
    private static int header(List<String> lines, String section) {
        Pattern title = Pattern.compile("\\s*\\[\\s*" + Pattern.quote(section) + "\\s*]\\s*(#.*)?");
        for (int i = 0; i < lines.size(); i++) {
            if (title.matcher(lines.get(i)).matches()) {
                return i;
            }
        }
        return -1;
    }

    /** 这一节最后一个键的下一行；后面的空行和注释算下一节的。 */
    private static int end(List<String> lines, String section) {
        int start = section.isEmpty() ? 0 : header(lines, section) + 1;
        int end = start;
        for (int i = start; i < lines.size() && !lines.get(i).stripLeading().startsWith("["); i++) {
            String line = lines.get(i).strip();
            if (!line.isEmpty() && !line.startsWith("#")) {
                end = i + 1;
            }
        }
        return end;
    }
}
