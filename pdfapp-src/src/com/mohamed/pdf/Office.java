package com.mohamed.pdf;

import org.xml.sax.Attributes;
import org.xml.sax.InputSource;
import org.xml.sax.helpers.DefaultHandler;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import javax.xml.parsers.SAXParser;
import javax.xml.parsers.SAXParserFactory;

/**
 * Reads the text out of the two Office formats he is likely to meet: .docx and .xlsx.
 * Read only, plain JDK + SAX so the phone never has to hold a whole document tree, and so
 * the same code can be exercised by the desktop harness.
 */
public final class Office {

    public static final int MAX_ROWS_PER_SHEET = 2000;
    public static final int MAX_COLS = 64;
    public static final int MAX_CELL_CHARS = 400;
    public static final int MAX_TOTAL_CHARS = 600000;

    private Office() {
    }

    // ------------------------------------------------------------------ model

    public static final class Run {
        public final String text;
        public final boolean bold;
        public final boolean italic;
        public final boolean underline;

        Run(String text, boolean bold, boolean italic, boolean underline) {
            this.text = text;
            this.bold = bold;
            this.italic = italic;
            this.underline = underline;
        }
    }

    public static final class Para {
        /** 0 = body text, 1..3 = heading level. */
        public final int heading;
        public final List<Run> runs = new ArrayList<>();

        Para(int heading) {
            this.heading = heading;
        }

        public String text() {
            StringBuilder b = new StringBuilder();
            for (Run r : runs) b.append(r.text);
            return b.toString();
        }
    }

    public static final class Sheet {
        public final String name;
        public final List<String[]> rows = new ArrayList<>();
        public int width;

        Sheet(String name) {
            this.name = name;
        }
    }

    // ---------------------------------------------------------------- helpers

    private static SAXParser parser() throws Exception {
        SAXParserFactory f = SAXParserFactory.newInstance();
        f.setNamespaceAware(true);
        try {
            f.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        } catch (Throwable ignored) {
        }
        try {
            f.setFeature("http://xml.org/sax/features/external-general-entities", false);
            f.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
        } catch (Throwable ignored) {
        }
        return f.newSAXParser();
    }

    private static void parse(InputStream in, DefaultHandler h) throws Exception {
        Reader r = new InputStreamReader(in, "UTF-8");
        InputSource src = new InputSource(r);
        parser().parse(src, h);
    }

    private static String local(String qName) {
        int i = qName.indexOf(':');
        return i < 0 ? qName : qName.substring(i + 1);
    }

    /** Looks an attribute up by local name: Office writes most of them as w:val, r:id, ... */
    private static String attr(Attributes a, String name) {
        if (a == null) return null;
        for (int i = 0; i < a.getLength(); i++) {
            String ln = a.getLocalName(i);
            if (ln == null || ln.isEmpty()) ln = local(a.getQName(i));
            if (name.equals(ln)) return a.getValue(i);
        }
        return null;
    }

    private static boolean on(Attributes a, String name) {
        String v = attr(a, name);
        if (v == null) return true;
        return !("0".equals(v) || "false".equals(v) || "none".equals(v));
    }

    // ------------------------------------------------------------------ docx

    public static List<Para> docx(File f) throws IOException {
        ZipFile zip = new ZipFile(f);
        try {
            ZipEntry e = zip.getEntry("word/document.xml");
            if (e == null) throw new IOException("not a docx");
            DocxHandler h = new DocxHandler();
            parse(zip.getInputStream(e), h);
            h.flush();
            return h.out;
        } catch (IOException io) {
            throw io;
        } catch (Exception ex) {
            throw new IOException("docx parse failed: " + ex.getMessage());
        } finally {
            zip.close();
        }
    }

    private static final class DocxHandler extends DefaultHandler {
        final List<Para> out = new ArrayList<>();
        private Para cur;
        private final StringBuilder text = new StringBuilder();
        private String style = "";
        private int outline = 0;
        private boolean inText = false;
        private boolean inInstr = false;
        private int tableDepth = 0;
        private boolean firstCellInRow = true;
        private boolean runBold, runItalic, runUnderline, inRunProps;
        private int chars = 0;

        @Override
        public void startElement(String uri, String ln, String qName, Attributes a) {
            String n = ln == null || ln.isEmpty() ? local(qName) : ln;
            if ("tbl".equals(n)) {
                tableDepth++;
                firstCellInRow = true;
            } else if ("tr".equals(n)) {
                flushLine();
                firstCellInRow = true;
            } else if ("tc".equals(n)) {
                if (!firstCellInRow) text.append(" | ");
                firstCellInRow = false;
            } else if ("p".equals(n)) {
                if (tableDepth == 0 && text.length() > 0) flushLine();
                style = "";
                outline = 0;
            } else if ("r".equals(n)) {
                runBold = runItalic = runUnderline = false;
                inRunProps = false;
            } else if ("rPr".equals(n)) {
                inRunProps = true;
            } else if ("t".equals(n)) {
                inText = true;
            } else if ("instrText".equals(n)) {
                inInstr = true;
            } else if ("br".equals(n) || "cr".equals(n)) {
                text.append('\n');
            } else if ("tab".equals(n)) {
                text.append('\t');
            } else if ("noBreakHyphen".equals(n)) {
                text.append('-');
            } else if (inRunProps && "b".equals(n)) {
                runBold = on(a, "val");
            } else if (inRunProps && "i".equals(n)) {
                runItalic = on(a, "val");
            } else if (inRunProps && "u".equals(n)) {
                runUnderline = on(a, "val");
            } else if ("pStyle".equals(n)) {
                String v = attr(a, "val");
                if (v != null) style = v;
            } else if ("outlineLvl".equals(n)) {
                try {
                    outline = Integer.parseInt(attr(a, "val")) + 1;
                } catch (Throwable ignored) {
                }
            }
        }

        @Override
        public void characters(char[] ch, int start, int len) {
            if (inText && !inInstr && chars < MAX_TOTAL_CHARS) {
                text.append(ch, start, len);
                chars += len;
            }
        }

        @Override
        public void endElement(String uri, String ln, String qName) {
            String n = ln == null || ln.isEmpty() ? local(qName) : ln;
            if ("t".equals(n)) {
                inText = false;
            } else if ("instrText".equals(n)) {
                inInstr = false;
            } else if ("rPr".equals(n)) {
                inRunProps = false;
            } else if ("r".equals(n)) {
                if (text.length() > 0) {
                    current().runs.add(new Run(text.toString(), runBold, runItalic, runUnderline));
                    text.setLength(0);
                }
            } else if ("p".equals(n)) {
                if (tableDepth == 0) {
                    flushLine();
                } else if (text.length() > 0) {
                    current().runs.add(new Run(text.toString(), false, false, false));
                    text.setLength(0);
                }
            } else if ("tc".equals(n)) {
                if (text.length() > 0) {
                    current().runs.add(new Run(text.toString(), false, false, false));
                    text.setLength(0);
                }
            } else if ("tbl".equals(n)) {
                if (tableDepth > 0) tableDepth--;
                if (tableDepth == 0) flushLine();
            }
        }

        private Para current() {
            if (cur == null) cur = new Para(level());
            return cur;
        }

        private int level() {
            if (outline > 0 && outline <= 3) return outline;
            String s = style == null ? "" : style.toLowerCase();
            if (s.contains("title")) return 1;
            int i = s.indexOf("heading");
            if (i >= 0) {
                for (int j = i + 7; j < s.length(); j++) {
                    char c = s.charAt(j);
                    if (c >= '1' && c <= '9') return Math.min(3, c - '0');
                }
                return 1;
            }
            return 0;
        }

        /** Ends the paragraph being built, dropping runs that hold nothing but spaces. */
        void flushLine() {
            if (text.length() > 0) {
                current().runs.add(new Run(text.toString(), false, false, false));
                text.setLength(0);
            }
            if (cur != null) {
                boolean any = false;
                for (Run r : cur.runs) {
                    if (r.text != null && r.text.trim().length() > 0) {
                        any = true;
                        break;
                    }
                }
                if (any) out.add(cur);
                cur = null;
            }
        }

        void flush() {
            flushLine();
        }
    }

    // ------------------------------------------------------------------ xlsx

    public static List<Sheet> xlsx(File f) throws IOException {
        ZipFile zip = new ZipFile(f);
        try {
            List<String> shared = readSharedStrings(zip);
            Map<String, String> rels = readRels(zip);
            List<String[]> sheets = readWorkbook(zip);
            List<Sheet> out = new ArrayList<>();
            for (String[] s : sheets) {
                String target = rels.get(s[1]);
                if (target == null) continue;
                if (target.startsWith("/")) target = target.substring(1);
                else if (!target.startsWith("xl/")) target = "xl/" + target;
                ZipEntry e = zip.getEntry(target);
                if (e == null) continue;
                Sheet sheet = new Sheet(s[0]);
                parse(zip.getInputStream(e), new SheetHandler(sheet, shared));
                if (!sheet.rows.isEmpty()) out.add(sheet);
            }
            return out;
        } catch (IOException io) {
            throw io;
        } catch (Exception ex) {
            throw new IOException("xlsx parse failed: " + ex.getMessage());
        } finally {
            zip.close();
        }
    }

    private static List<String> readSharedStrings(ZipFile zip) throws Exception {
        final List<String> list = new ArrayList<>();
        ZipEntry e = zip.getEntry("xl/sharedStrings.xml");
        if (e == null) return list;
        parse(zip.getInputStream(e), new DefaultHandler() {
            private final StringBuilder buf = new StringBuilder();
            private boolean inT = false;
            private boolean inPhonetic = false;

            @Override
            public void startElement(String u, String ln, String q, Attributes a) {
                String n = ln == null || ln.isEmpty() ? local(q) : ln;
                if ("rPh".equals(n)) inPhonetic = true;
                else if ("t".equals(n) && !inPhonetic) inT = true;
            }

            @Override
            public void characters(char[] ch, int s, int l) {
                if (inT) buf.append(ch, s, l);
            }

            @Override
            public void endElement(String u, String ln, String q) {
                String n = ln == null || ln.isEmpty() ? local(q) : ln;
                if ("t".equals(n)) inT = false;
                else if ("rPh".equals(n)) inPhonetic = false;
                else if ("si".equals(n)) {
                    list.add(buf.toString());
                    buf.setLength(0);
                }
            }
        });
        return list;
    }

    private static Map<String, String> readRels(ZipFile zip) throws Exception {
        final Map<String, String> map = new HashMap<>();
        ZipEntry e = zip.getEntry("xl/_rels/workbook.xml.rels");
        if (e == null) return map;
        parse(zip.getInputStream(e), new DefaultHandler() {
            @Override
            public void startElement(String u, String ln, String q, Attributes a) {
                String id = a.getValue("Id");
                String t = a.getValue("Target");
                if (id != null && t != null) map.put(id, t);
            }
        });
        return map;
    }

    private static List<String[]> readWorkbook(ZipFile zip) throws Exception {
        final List<String[]> list = new ArrayList<>();
        ZipEntry e = zip.getEntry("xl/workbook.xml");
        if (e == null) throw new IOException("not an xlsx");
        parse(zip.getInputStream(e), new DefaultHandler() {
            @Override
            public void startElement(String u, String ln, String q, Attributes a) {
                String n = ln == null || ln.isEmpty() ? local(q) : ln;
                if (!"sheet".equals(n)) return;
                String name = attr(a, "name");
                String rid = a.getValue("http://schemas.openxmlformats.org/officeDocument/2006/relationships", "id");
                if (rid == null) rid = a.getValue("r:id");
                list.add(new String[]{name == null ? "Sheet" : name, rid == null ? "" : rid});
            }
        });
        return list;
    }

    private static int colIndex(String ref) {
        if (ref == null) return -1;
        int n = 0;
        int i = 0;
        for (; i < ref.length(); i++) {
            char c = ref.charAt(i);
            if (c >= 'A' && c <= 'Z') n = n * 26 + (c - 'A' + 1);
            else if (c >= 'a' && c <= 'z') n = n * 26 + (c - 'a' + 1);
            else break;
        }
        return n <= 0 ? -1 : n - 1;
    }

    private static final class SheetHandler extends DefaultHandler {
        private final Sheet sheet;
        private final List<String> shared;
        private final StringBuilder buf = new StringBuilder();
        private boolean inV = false;
        private boolean inT = false;
        private String type;
        private int col = -1;
        private int nextCol = 0;
        private String[] row;
        private boolean rowOpen;

        SheetHandler(Sheet sheet, List<String> shared) {
            this.sheet = sheet;
            this.shared = shared;
        }

        @Override
        public void startElement(String u, String ln, String q, Attributes a) {
            String n = ln == null || ln.isEmpty() ? local(q) : ln;
            if ("row".equals(n)) {
                if (sheet.rows.size() >= MAX_ROWS_PER_SHEET) {
                    rowOpen = false;
                    return;
                }
                row = new String[MAX_COLS];
                rowOpen = true;
                nextCol = 0;
            } else if (rowOpen && "c".equals(n)) {
                String ref = attr(a, "r");
                int idx = colIndex(ref);
                col = idx >= 0 ? idx : nextCol;
                nextCol = col + 1;
                type = attr(a, "t");
                buf.setLength(0);
            } else if (rowOpen && "v".equals(n)) {
                inV = true;
            } else if (rowOpen && "t".equals(n)) {
                inT = true;
            }
        }

        @Override
        public void characters(char[] ch, int s, int l) {
            if (inV || inT) buf.append(ch, s, l);
        }

        @Override
        public void endElement(String u, String ln, String q) {
            String n = ln == null || ln.isEmpty() ? local(q) : ln;
            if ("v".equals(n)) inV = false;
            else if ("t".equals(n)) inT = false;
            else if ("c".equals(n) && rowOpen) {
                String val = buf.toString();
                buf.setLength(0);
                if ("s".equals(type)) {
                    try {
                        int i = (int) Double.parseDouble(val.trim());
                        val = i >= 0 && i < shared.size() ? shared.get(i) : "";
                    } catch (Throwable t) {
                        val = "";
                    }
                } else if ("b".equals(type)) {
                    val = "1".equals(val.trim()) ? "TRUE" : "FALSE";
                }
                if (val != null && val.length() > MAX_CELL_CHARS) val = val.substring(0, MAX_CELL_CHARS) + "…";
                if (col >= 0 && col < MAX_COLS) row[col] = val;
                col = -1;
                type = null;
            } else if ("row".equals(n) && rowOpen) {
                rowOpen = false;
                int last = -1;
                for (int i = 0; i < MAX_COLS; i++) {
                    if (row[i] != null && row[i].trim().length() > 0) last = i;
                }
                if (last >= 0) {
                    String[] keep = new String[last + 1];
                    System.arraycopy(row, 0, keep, 0, last + 1);
                    for (int i = 0; i < keep.length; i++) if (keep[i] == null) keep[i] = "";
                    sheet.rows.add(keep);
                    if (keep.length > sheet.width) sheet.width = keep.length;
                }
                row = null;
            }
        }
    }

    // ------------------------------------------------------------------ text

    public static String plainText(File f) throws IOException {
        byte[] data = readAll(f);
        String s = new String(data, "UTF-8");
        if (s.length() > 0 && s.charAt(0) == '\uFEFF') s = s.substring(1);
        if (s.length() > MAX_TOTAL_CHARS) s = s.substring(0, MAX_TOTAL_CHARS);
        return s;
    }

    private static byte[] readAll(File f) throws IOException {
        InputStream in = new java.io.FileInputStream(f);
        try {
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[64 * 1024];
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
                if (out.size() > MAX_TOTAL_CHARS * 4) break;
            }
            return out.toByteArray();
        } finally {
            in.close();
        }
    }

    /** True when this file name looks like something the text viewer can open. */
    public static boolean isOfficeName(String name) {
        if (name == null) return false;
        String n = name.toLowerCase();
        return n.endsWith(".docx") || n.endsWith(".xlsx") || n.endsWith(".txt")
                || n.endsWith(".md") || n.endsWith(".csv") || n.endsWith(".log");
    }

    public static boolean isOfficeMime(String mime) {
        if (mime == null) return false;
        String m = mime.toLowerCase();
        return m.contains("wordprocessingml") || m.contains("spreadsheetml")
                || m.startsWith("text/") || m.equals("application/rtf");
    }

    /** Word/Excel/plain text, picked by the file name. Throws when it cannot be read. */
    public static Object open(File f, String name) throws IOException {
        String n = name == null ? f.getName().toLowerCase() : name.toLowerCase();
        if (n.endsWith(".docx")) return docx(f);
        if (n.endsWith(".xlsx")) return xlsx(f);
        return plainText(f);
    }

    /** Small helper so the activity can show what it is looking at. */
    public static String describe(String name) {
        String n = name == null ? "" : name.toLowerCase();
        if (n.endsWith(".docx")) return "مستند وورد · قراءة فقط";
        if (n.endsWith(".xlsx")) return "جدول إكسيل · قراءة فقط";
        return "ملف نصي";
    }
}
