package com.docuMind.backend.support;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

// Invented Word files (.docx) for the tests, written as Word writes them: paragraphs, Word's automatic
// numbering (list 1: "1-" for questions at level 0, "a)" for options at level 1), a soft line
// break, deleted (tracked) text, tables. Never a real trainer file.
public final class TestDocx {

    private final List<String> body = new ArrayList<>();

    public static TestDocx create() {
        return new TestDocx();
    }

    // a plain paragraph
    public TestDocx p(String text) {
        body.add("<w:p>" + run(text) + "</w:p>");
        return this;
    }

    // a paragraph of Word's list 1 at this level: 0 shows "1-", "2-"…, 1 shows "a)", "b)"…
    public TestDocx numbered(int level, String text) {
        body.add("<w:p><w:pPr><w:numPr><w:ilvl w:val=\"" + level + "\"/><w:numId w:val=\"1\"/></w:numPr></w:pPr>"
            + run(text) + "</w:p>");
        return this;
    }

    // one paragraph whose lines are separated by soft line breaks (Shift+Enter)
    public TestDocx lines(String... lines) {
        StringBuilder p = new StringBuilder("<w:p>");
        for (int i = 0; i < lines.length; i++)
            p.append(i == 0 ? "" : "<w:r><w:br/></w:r>").append(run(lines[i]));
        body.add(p.append("</w:p>").toString());
        return this;
    }

    // a paragraph with text deleted in tracked changes: only kept shows
    public TestDocx withDeleted(String kept, String deleted) {
        body.add("<w:p>" + run(kept) + "<w:del w:id=\"1\" w:author=\"x\"><w:r><w:delText>" + escape(deleted)
            + "</w:delText></w:r></w:del></w:p>");
        return this;
    }

    // a table, one row per array
    public TestDocx table(String[]... rows) {
        StringBuilder t = new StringBuilder("<w:tbl>");
        for (String[] row : rows) {
            t.append("<w:tr>");
            for (String cell : row)
                t.append("<w:tc><w:p>").append(run(cell)).append("</w:p></w:tc>");
            t.append("</w:tr>");
        }
        body.add(t.append("</w:tbl>").toString());
        return this;
    }

    public byte[] bytes() throws IOException {
        return zip(document(String.join("", body)), NUMBERING);
    }

    // a .docx whose document.xml is exactly this XML (to try hostile content)
    public static byte[] withDocumentXml(String xml) throws IOException {
        return zip(xml, NUMBERING);
    }

    private static String document(String body) {
        return "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
            + "<w:document xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\"><w:body>"
            + body + "<w:sectPr/></w:body></w:document>";
    }

    private static final String NUMBERING = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
        + "<w:numbering xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\">"
        + "<w:abstractNum w:abstractNumId=\"0\">"
        + "<w:lvl w:ilvl=\"0\"><w:start w:val=\"1\"/><w:numFmt w:val=\"decimal\"/><w:lvlText w:val=\"%1-\"/></w:lvl>"
        + "<w:lvl w:ilvl=\"1\"><w:start w:val=\"1\"/><w:numFmt w:val=\"lowerLetter\"/><w:lvlText w:val=\"%2)\"/></w:lvl>"
        + "</w:abstractNum><w:num w:numId=\"1\"><w:abstractNumId w:val=\"0\"/></w:num></w:numbering>";

    private static byte[] zip(String document, String numbering) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(out)) {
            zip.putNextEntry(new ZipEntry("[Content_Types].xml"));
            zip.write("<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\"/>".getBytes(StandardCharsets.UTF_8));
            zip.putNextEntry(new ZipEntry("word/document.xml"));
            zip.write(document.getBytes(StandardCharsets.UTF_8));
            zip.putNextEntry(new ZipEntry("word/numbering.xml"));
            zip.write(numbering.getBytes(StandardCharsets.UTF_8));
        }
        return out.toByteArray();
    }

    private static String run(String text) {
        return "<w:r><w:t xml:space=\"preserve\">" + escape(text) + "</w:t></w:r>";
    }

    private static String escape(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }
}
