package com.termux.app.resources;

import org.junit.Test;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.xml.parsers.DocumentBuilderFactory;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * Keeps every translated string resource in step with the default one.
 *
 * Scans ALL {@code values*}{@code /*strings*.xml} files (so it also covers
 * the {@code strings_baby_p*.xml} files other work adds) and checks, per
 * locale folder: the same set of translatable keys as the default folder,
 * the same format specifiers (a missing or different one crashes at runtime
 * in {@code String.format}), no mixed positional/non-positional arguments,
 * and no unescaped apostrophes (aapt rejects them).
 *
 * Plain JVM, no Robolectric: it only reads XML from the source tree.
 */
public class StringResourceParityTest {

    private static final Pattern LOCALE_DIR = Pattern.compile("values-[a-z]{2,3}(-r[A-Z]{2})?");
    private static final Pattern FORMAT_SPEC =
        Pattern.compile("%(?:(\\d+)\\$)?[-#+0,(]*\\d*(?:\\.\\d+)?([a-zA-Z%])");

    private static File resDir() {
        File res = new File("src/main/res");
        if (!res.isDirectory()) res = new File("app/src/main/res");
        assertTrue("res directory not found from " + new File(".").getAbsolutePath(), res.isDirectory());
        return res;
    }

    /** key to raw value, over every strings file of one values folder. */
    private static Map<String, String> load(File valuesDir) throws Exception {
        Map<String, String> out = new TreeMap<>();
        File[] files = valuesDir.listFiles((dir, name) -> name.endsWith(".xml") && name.contains("strings"));
        if (files == null) return out;
        for (File file : files) {
            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            Document doc = factory.newDocumentBuilder().parse(file);
            NodeList nodes = doc.getDocumentElement().getChildNodes();
            for (int i = 0; i < nodes.getLength(); i++) {
                Node node = nodes.item(i);
                if (!(node instanceof Element)) continue;
                Element element = (Element) node;
                if ("false".equals(element.getAttribute("translatable"))) continue;
                String name = element.getAttribute("name");
                if (name.isEmpty()) continue;
                String tag = element.getTagName();
                if (!tag.equals("string") && !tag.equals("plurals") && !tag.equals("string-array")) continue;
                String key = tag + ":" + name;
                if (out.containsKey(key)) {
                    fail("Duplicate " + key + " in " + valuesDir.getName() + " (" + file.getName() + ")");
                }
                out.put(key, element.getTextContent());
            }
        }
        return out;
    }

    private static List<File> localeDirs(File res) throws Exception {
        List<File> dirs = new ArrayList<>();
        File[] all = res.listFiles();
        if (all == null) return dirs;
        for (File dir : all) {
            if (dir.isDirectory() && LOCALE_DIR.matcher(dir.getName()).matches()
                && !load(dir).isEmpty()) {
                dirs.add(dir);
            }
        }
        Collections.sort(dirs);
        return dirs;
    }

    /** Sorted list of conversion specs, e.g. "1$s", "2$d"; "%%" is ignored. */
    static List<String> specs(String value) {
        List<String> specs = new ArrayList<>();
        Matcher matcher = FORMAT_SPEC.matcher(value);
        int implicitIndex = 0;
        while (matcher.find()) {
            String conversion = matcher.group(2);
            if (conversion.equals("%") || conversion.equals("n")) continue;
            String index = matcher.group(1);
            if (index == null) index = "_" + (++implicitIndex);
            specs.add(index + "$" + conversion);
        }
        Collections.sort(specs);
        return specs;
    }

    @Test
    public void everyLocaleHasExactlyTheDefaultKeys() throws Exception {
        File res = resDir();
        Map<String, String> base = load(new File(res, "values"));
        assertTrue("default strings not found", base.size() > 100);
        List<String> problems = new ArrayList<>();
        for (File dir : localeDirs(res)) {
            Map<String, String> locale = load(dir);
            TreeSet<String> missing = new TreeSet<>(base.keySet());
            missing.removeAll(locale.keySet());
            TreeSet<String> extra = new TreeSet<>(locale.keySet());
            extra.removeAll(base.keySet());
            if (!missing.isEmpty()) problems.add(dir.getName() + " is missing " + missing);
            if (!extra.isEmpty()) problems.add(dir.getName() + " has keys the default lacks " + extra);
        }
        assertTrue(String.join("\n", problems), problems.isEmpty());
    }

    @Test
    public void formatArgumentsMatchTheDefaultInEveryLocale() throws Exception {
        File res = resDir();
        Map<String, String> base = load(new File(res, "values"));
        List<String> problems = new ArrayList<>();
        for (File dir : localeDirs(res)) {
            Map<String, String> locale = load(dir);
            for (Map.Entry<String, String> entry : base.entrySet()) {
                String translated = locale.get(entry.getKey());
                if (translated == null) continue; // reported by the key test
                List<String> expected = specs(entry.getValue());
                List<String> actual = specs(translated);
                // Compare by conversion type only when the default has implicit
                // (non-positional) arguments, since a translation may reorder.
                if (!expected.equals(actual)) {
                    problems.add(dir.getName() + " " + entry.getKey()
                        + ": format arguments " + actual + " differ from default " + expected);
                }
            }
        }
        assertTrue(String.join("\n", problems), problems.isEmpty());
    }

    @Test
    public void multipleArgumentsArePositional() throws Exception {
        File res = resDir();
        List<String> problems = new ArrayList<>();
        List<File> dirs = new ArrayList<>(localeDirs(res));
        dirs.add(new File(res, "values"));
        for (File dir : dirs) {
            for (Map.Entry<String, String> entry : load(dir).entrySet()) {
                List<String> specs = specs(entry.getValue());
                int implicit = 0;
                for (String spec : specs) if (spec.startsWith("_")) implicit++;
                if (specs.size() > 1 && implicit > 0) {
                    problems.add(dir.getName() + " " + entry.getKey()
                        + " has several arguments that are not positional (%1$s style): " + specs);
                }
            }
        }
        assertTrue(String.join("\n", problems), problems.isEmpty());
    }

    @Test
    public void noUnescapedApostrophes() throws Exception {
        File res = resDir();
        List<String> problems = new ArrayList<>();
        List<File> dirs = new ArrayList<>(localeDirs(res));
        dirs.add(new File(res, "values"));
        for (File dir : dirs) {
            for (Map.Entry<String, String> entry : load(dir).entrySet()) {
                if (entry.getKey().startsWith("string-array:") || entry.getKey().startsWith("plurals:")) continue;
                String value = entry.getValue().trim();
                boolean quoted = value.length() >= 2 && value.startsWith("\"") && value.endsWith("\"");
                if (quoted) continue;
                if (hasUnescapedApostrophe(value)) {
                    problems.add(dir.getName() + " " + entry.getKey() + " has an unescaped apostrophe");
                }
            }
        }
        assertTrue(String.join("\n", problems), problems.isEmpty());
    }

    static boolean hasUnescapedApostrophe(String value) {
        for (int i = 0; i < value.length(); i++) {
            if (value.charAt(i) == '\'' && (i == 0 || value.charAt(i - 1) != '\\')) return true;
        }
        return false;
    }

    @Test
    public void specParserHandlesCommonCases() {
        assertEquals(Collections.singletonList("1$s"), specs("Hello %1$s!"));
        assertEquals(Collections.emptyList(), specs("100%% sure"));
        assertEquals(2, specs("%1$s of %2$d").size());
        assertEquals(Collections.singletonList("_1$d"), specs("%d items"));
        assertEquals(Collections.emptyList(), specs("50% off"));
    }
}
