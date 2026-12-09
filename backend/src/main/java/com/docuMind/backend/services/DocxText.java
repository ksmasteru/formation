package com.docuMind.backend.services;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.xml.sax.ErrorHandler;
import org.xml.sax.SAXException;
import org.xml.sax.SAXParseException;

// The text of a Word file (.docx) for the readers (QcmFormat, then the model), as Word shows it
// (DESIGN D-53): one line per paragraph, Word's automatic numbering written out ("1-", "a)": it is
// not in the text, only in numbering.xml), a line break inside a paragraph as a new line, and a table
// row as one line with its cells separated by tabs. Headers, footers, comments, text boxes and
// deleted (tracked) text are left out. JDK only: a .docx is a zip of XML parts. The file comes from
// a user, so no DTD or external entity is ever read and every part is size-capped.
public final class DocxText {

    private DocxText() {}

    public static final String CONTENT_TYPE = "application/vnd.openxmlformats-officedocument.wordprocessingml.document";

    private static final String W = "http://schemas.openxmlformats.org/wordprocessingml/2006/main";
    private static final String DOCUMENT = "word/document.xml";
    private static final String NUMBERING = "word/numbering.xml";
    private static final String STYLES = "word/styles.xml";
    // uncompressed bytes of one part: a zip bomb stops here
    static final long MAX_PART = 25L * 1024 * 1024;

    // a zip holding word/document.xml (an old binary .doc is not one)
    public static boolean isDocx(byte[] bytes) {
        if (bytes == null || bytes.length < 4 || bytes[0] != 'P' || bytes[1] != 'K' || bytes[2] != 3 || bytes[3] != 4)
            return false;
        try (ZipInputStream in = new ZipInputStream(new ByteArrayInputStream(bytes))) {
            for (ZipEntry e; (e = in.getNextEntry()) != null; )
                if (DOCUMENT.equals(e.getName()))
                    return true;
        } catch (IOException | IllegalArgumentException e) {
            return false;
        }
        return false;
    }

    public static String text(byte[] docx) throws IOException {
        Map<String, byte[]> parts = parts(docx);
        if (!parts.containsKey(DOCUMENT))
            throw new IOException("not a Word document");
        Numbering numbering = new Numbering(parse(parts.get(NUMBERING)), parse(parts.get(STYLES)));
        Element body = child(parse(parts.get(DOCUMENT)).getDocumentElement(), "body");
        StringBuilder out = new StringBuilder();
        if (body != null)
            block(body, numbering, out);
        return out.toString();
    }

    // ---- the body ----

    private static void block(Element parent, Numbering numbering, StringBuilder out) {
        for (Element e : children(parent)) {
            switch (e.getLocalName()) {
                case "p" -> out.append(paragraph(e, numbering)).append('\n');
                case "tbl" -> table(e, numbering, out);
                case "sdt" -> {
                    Element content = child(e, "sdtContent");
                    if (content != null)
                        block(content, numbering, out);
                }
                default -> { }   // section properties, bookmarks…
            }
        }
    }

    // a row per line, its cells separated by tabs: "1<TAB>b" reads like "1 b"
    private static void table(Element tbl, Numbering numbering, StringBuilder out) {
        for (Element tr : children(tbl)) {
            if (!tr.getLocalName().equals("tr"))
                continue;
            List<String> cells = new ArrayList<>();
            for (Element tc : children(tr)) {
                if (!tc.getLocalName().equals("tc"))
                    continue;
                StringBuilder cell = new StringBuilder();
                block(tc, numbering, cell);
                cells.add(cell.toString().strip().replaceAll("\\s*\\n\\s*", " "));
            }
            out.append(String.join("\t", cells)).append('\n');
        }
    }

    private static String paragraph(Element p, Numbering numbering) {
        StringBuilder text = new StringBuilder();
        runs(p, text);
        String label = numbering.label(p);
        return label.isEmpty() ? text.toString() : label + " " + text;
    }

    // the visible text, in order: text, tabs and line breaks; never deleted text, field codes or
    // properties. Elements outside Word's namespace (drawings, text boxes, alternate content) are skipped
    private static void runs(Element node, StringBuilder out) {
        for (Element e : children(node)) {
            switch (e.getLocalName()) {
                case "t" -> out.append(e.getTextContent());
                case "tab", "ptab" -> out.append('\t');
                case "br", "cr" -> out.append('\n');
                case "noBreakHyphen" -> out.append('-');
                case "del", "moveFrom", "pPr", "rPr", "sdtPr", "instrText", "delText", "fldData", "softHyphen" -> { }
                default -> runs(e, out);   // a run, a hyperlink, an insertion, a simple field…
            }
        }
    }

    // ---- Word's automatic numbering ----

    // The label Word shows before a numbered paragraph. Counters go per list (numId) and level; a
    // level counts up, and the levels below it start again (options a) b) under each question).
    private static final class Numbering {
        record Level(int start, String format, String text) {}

        private final Map<String, Map<Integer, Level>> abstracts = new HashMap<>();
        private final Map<String, String> numToAbstract = new HashMap<>();
        private final Map<String, Map<Integer, Integer>> startOverrides = new HashMap<>();
        private final Map<String, Element> styles = new HashMap<>();
        private final Map<String, int[]> counters = new HashMap<>();

        Numbering(Document numbering, Document stylesPart) {
            if (numbering != null) {
                for (Element e : children(numbering.getDocumentElement())) {
                    if (e.getLocalName().equals("abstractNum")) {
                        Map<Integer, Level> levels = new HashMap<>();
                        for (Element lvl : children(e))
                            if (lvl.getLocalName().equals("lvl"))
                                levels.put(intAttr(lvl, "ilvl", 0), level(lvl));
                        abstracts.put(attr(e, "abstractNumId"), levels);
                    }
                    else if (e.getLocalName().equals("num")) {
                        String numId = attr(e, "numId");
                        numToAbstract.put(numId, val(child(e, "abstractNumId")));
                        Map<Integer, Integer> overrides = new HashMap<>();
                        for (Element o : children(e))
                            if (o.getLocalName().equals("lvlOverride") && child(o, "startOverride") != null)
                                overrides.put(intAttr(o, "ilvl", 0), parseInt(val(child(o, "startOverride")), 1));
                        startOverrides.put(numId, overrides);
                    }
                }
            }
            if (stylesPart != null)
                for (Element s : children(stylesPart.getDocumentElement()))
                    if (s.getLocalName().equals("style") && attr(s, "styleId") != null)
                        styles.put(attr(s, "styleId"), s);
        }

        private static Level level(Element lvl) {
            return new Level(parseInt(val(child(lvl, "start")), 1),
                val(child(lvl, "numFmt")) == null ? "decimal" : val(child(lvl, "numFmt")),
                val(child(lvl, "lvlText")) == null ? "" : val(child(lvl, "lvlText")));
        }

        String label(Element p) {
            Element pPr = child(p, "pPr");
            Element numPr = pPr == null ? null : child(pPr, "numPr");
            String numId = numPr == null ? null : val(child(numPr, "numId"));
            Integer ilvl = numPr == null || child(numPr, "ilvl") == null ? null : parseInt(val(child(numPr, "ilvl")), 0);
            // or the paragraph's style ("List Number"…), through its basedOn chain
            Element pStyle = pPr == null ? null : child(pPr, "pStyle");
            String styleId = pStyle == null ? null : val(pStyle);
            for (int depth = 0; numId == null && styleId != null && depth < 10; depth++) {
                Element style = styles.get(styleId);
                if (style == null)
                    break;
                Element sPr = child(style, "pPr");
                Element sNum = sPr == null ? null : child(sPr, "numPr");
                if (sNum != null) {
                    numId = val(child(sNum, "numId"));
                    if (ilvl == null && child(sNum, "ilvl") != null)
                        ilvl = parseInt(val(child(sNum, "ilvl")), 0);
                }
                Element basedOn = child(style, "basedOn");
                styleId = basedOn == null ? null : val(basedOn);
            }
            if (numId == null || numId.equals("0"))
                return "";
            int level = ilvl == null ? 0 : Math.max(0, Math.min(8, ilvl));
            Level lvl = levelOf(numId, level);
            if (lvl == null)
                return "";
            int[] c = counters.computeIfAbsent(numId, id -> {
                int[] init = new int[9];
                for (int l = 0; l < 9; l++)
                    init[l] = start(id, l) - 1;
                return init;
            });
            c[level]++;
            for (int l = level + 1; l < 9; l++)
                c[l] = start(numId, l) - 1;
            if (lvl.format().equals("bullet") || lvl.format().equals("none"))
                return "";
            StringBuilder label = new StringBuilder();
            String text = lvl.text();
            for (int i = 0; i < text.length(); i++) {
                char ch = text.charAt(i);
                if (ch == '%' && i + 1 < text.length() && Character.isDigit(text.charAt(i + 1))) {
                    int l = text.charAt(++i) - '1';
                    Level of = l >= 0 && l < 9 ? levelOf(numId, l) : null;
                    label.append(format(l >= 0 && l < 9 ? c[l] : 0, of == null ? "decimal" : of.format()));
                }
                else
                    label.append(ch);
            }
            return label.toString().strip();
        }

        private Level levelOf(String numId, int level) {
            Map<Integer, Level> levels = abstracts.get(numToAbstract.get(numId));
            return levels == null ? null : levels.get(level);
        }

        private int start(String numId, int level) {
            Integer override = startOverrides.getOrDefault(numId, Map.of()).get(level);
            if (override != null)
                return override;
            Level lvl = levelOf(numId, level);
            return lvl == null ? 1 : lvl.start();
        }
    }

    static String format(int n, String format) {
        return switch (format) {
            case "lowerLetter" -> letters(n).toLowerCase();
            case "upperLetter" -> letters(n);
            case "lowerRoman" -> roman(n).toLowerCase();
            case "upperRoman" -> roman(n);
            case "decimalZero" -> n < 10 ? "0" + n : String.valueOf(n);
            default -> String.valueOf(n);
        };
    }

    // Word's way: A … Z, then AA … ZZ, AAA…
    private static String letters(int n) {
        if (n < 1)
            return "";
        return String.valueOf((char) ('A' + (n - 1) % 26)).repeat((n - 1) / 26 + 1);
    }

    private static String roman(int n) {
        int[] values = { 1000, 900, 500, 400, 100, 90, 50, 40, 10, 9, 5, 4, 1 };
        String[] digits = { "M", "CM", "D", "CD", "C", "XC", "L", "XL", "X", "IX", "V", "IV", "I" };
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < values.length && n > 0; i++)
            for (; n >= values[i]; n -= values[i])
                out.append(digits[i]);
        return out.toString();
    }

    // ---- zip and XML ----

    private static Map<String, byte[]> parts(byte[] zip) throws IOException {
        Set<String> wanted = Set.of(DOCUMENT, NUMBERING, STYLES);
        Map<String, byte[]> out = new HashMap<>();
        try (ZipInputStream in = new ZipInputStream(new ByteArrayInputStream(zip))) {
            for (ZipEntry e; (e = in.getNextEntry()) != null; ) {
                if (!wanted.contains(e.getName()))
                    continue;
                ByteArrayOutputStream buf = new ByteArrayOutputStream();
                byte[] chunk = new byte[8192];
                long total = 0;
                for (int n; (n = in.read(chunk)) > 0; ) {
                    total += n;
                    if (total > MAX_PART)
                        throw new IOException("Word part too large: " + e.getName());
                    buf.write(chunk, 0, n);
                }
                out.put(e.getName(), buf.toByteArray());
            }
        } catch (IllegalArgumentException e) {
            throw new IOException("unreadable zip", e);
        }
        return out;
    }

    private static final ErrorHandler QUIET = new ErrorHandler() {
        @Override public void warning(SAXParseException e) { }
        @Override public void error(SAXParseException e) throws SAXException { throw e; }
        @Override public void fatalError(SAXParseException e) throws SAXException { throw e; }
    };

    // a DOCTYPE is refused outright (no entity expansion, no external file or URL is ever read)
    static Document parse(byte[] xml) throws IOException {
        if (xml == null)
            return null;
        try {
            DocumentBuilderFactory f = DocumentBuilderFactory.newInstance();
            f.setNamespaceAware(true);
            f.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            f.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            f.setFeature("http://xml.org/sax/features/external-general-entities", false);
            f.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
            f.setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false);
            f.setXIncludeAware(false);
            f.setExpandEntityReferences(false);
            DocumentBuilder builder = f.newDocumentBuilder();
            builder.setErrorHandler(QUIET);
            return builder.parse(new ByteArrayInputStream(xml));
        } catch (ParserConfigurationException | SAXException e) {
            throw new IOException("unreadable Word part", e);
        }
    }

    // the child elements in Word's namespace
    private static List<Element> children(Element parent) {
        List<Element> out = new ArrayList<>();
        if (parent == null)
            return out;
        for (Node n = parent.getFirstChild(); n != null; n = n.getNextSibling())
            if (n instanceof Element e && W.equals(e.getNamespaceURI()))
                out.add(e);
        return out;
    }

    private static Element child(Element parent, String name) {
        for (Element e : children(parent))
            if (e.getLocalName().equals(name))
                return e;
        return null;
    }

    private static String attr(Element e, String name) {
        return e.hasAttributeNS(W, name) ? e.getAttributeNS(W, name) : null;
    }

    private static int intAttr(Element e, String name, int fallback) {
        return parseInt(attr(e, name), fallback);
    }

    private static String val(Element e) {
        return e == null ? null : attr(e, "val");
    }

    private static int parseInt(String s, int fallback) {
        try {
            return s == null ? fallback : Integer.parseInt(s.strip());
        } catch (NumberFormatException e) {
            return fallback;
        }
    }
}
