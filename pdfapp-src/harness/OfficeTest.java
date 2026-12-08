import com.mohamed.pdf.Office;

import java.io.File;
import java.io.FileOutputStream;
import java.io.PrintStream;
import java.nio.charset.Charset;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Desktop test for the .docx / .xlsx readers: builds small files with java.util.zip and
 * checks what Office pulls back out of them. Runs the shipping class, not a copy.
 */
public class OfficeTest {

    static int fails = 0;

    public static void main(String[] args) throws Exception {
        File dir = new File("/tmp/officetest");
        dir.mkdirs();

        File docx = new File(dir, "t.docx");
        writeDocx(docx);
        List<Office.Para> paras = Office.docx(docx);
        System.out.println("docx paragraphs: " + paras.size());
        for (Office.Para p : paras) {
            StringBuilder flags = new StringBuilder();
            for (Office.Run r : p.runs) {
                if (r.bold) flags.append('B');
                if (r.italic) flags.append('I');
                if (r.underline) flags.append('U');
            }
            System.out.println("  h" + p.heading + " [" + flags + "] " + p.text().replace("\n", "\\n"));
        }
        check("docx paragraph count", paras.size() == 4);
        check("docx heading detected", paras.get(0).heading == 1);
        check("docx heading text", paras.get(0).text().equals("المعادلات"));
        check("docx bold run", paras.get(1).runs.get(0).bold && paras.get(1).runs.get(0).text.equals("قانون "));
        check("docx plain run follows", paras.get(1).text().equals("قانون مساحة المثلث"));
        check("docx table row kept on one line", paras.get(2).text().contains("|"));
        check("docx second table row", paras.get(3).text().contains("4 | 5"));

        File xlsx = new File(dir, "t.xlsx");
        writeXlsx(xlsx);
        List<Office.Sheet> sheets = Office.xlsx(xlsx);
        System.out.println("xlsx sheets: " + sheets.size());
        for (Office.Sheet s : sheets) {
            System.out.println("  sheet " + s.name + " rows " + s.rows.size() + " width " + s.width);
            for (String[] row : s.rows) System.out.println("    " + String.join(" | ", row));
        }
        check("xlsx sheet count", sheets.size() == 1);
        check("xlsx sheet name", sheets.get(0).name.equals("الدرجات"));
        check("xlsx row count", sheets.get(0).rows.size() == 3);
        check("xlsx shared string", sheets.get(0).rows.get(0)[0].equals("الاسم"));
        check("xlsx number", sheets.get(0).rows.get(1)[1].equals("12.5"));
        check("xlsx gap filled", sheets.get(0).rows.get(2)[1].equals(""));
        check("xlsx last cell", sheets.get(0).rows.get(2)[2].equals("سامر"));

        File txt = new File(dir, "t.txt");
        PrintStream ps = new PrintStream(new FileOutputStream(txt), true, "UTF-8");
        ps.println("سطر أول");
        ps.println("second line");
        ps.close();
        String s = Office.plainText(txt);
        check("text lines", s.contains("سطر أول") && s.contains("second line"));

        check("name routing docx", Office.isOfficeName("a.DOCX"));
        check("name routing pdf is not office", !Office.isOfficeName("a.pdf"));
        check("mime routing", Office.isOfficeMime("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"));

        System.out.println(fails == 0 ? "ALL OK" : fails + " FAILURES");
        if (fails != 0) System.exit(1);
    }

    static void check(String what, boolean ok) {
        System.out.println((ok ? "ok   " : "FAIL ") + what);
        if (!ok) fails++;
    }

    // --------------------------------------------------------------- fixtures

    static void writeDocx(File f) throws Exception {
        String doc = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
                + "<w:document xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\">"
                + "<w:body>"
                + "<w:p><w:pPr><w:pStyle w:val=\"Heading1\"/></w:pPr>"
                + "<w:r><w:t>المعادلات</w:t></w:r></w:p>"
                + "<w:p><w:r><w:rPr><w:b/></w:rPr><w:t>قانون </w:t></w:r>"
                + "<w:r><w:t>مساحة المثلث</w:t></w:r></w:p>"
                + "<w:tbl><w:tr><w:tc><w:p><w:r><w:t>1</w:t></w:r></w:p></w:tc>"
                + "<w:tc><w:p><w:r><w:t>2</w:t></w:r></w:p></w:tc>"
                + "<w:tc><w:p><w:r><w:t>3</w:t></w:r></w:p></w:tc></w:tr>"
                + "<w:tr><w:tc><w:p><w:r><w:t>4</w:t></w:r></w:p></w:tc>"
                + "<w:tc><w:p><w:r><w:t>5</w:t></w:r></w:p></w:tc></w:tr></w:tbl>"
                + "</w:body></w:document>";
        ZipOutputStream z = new ZipOutputStream(new FileOutputStream(f));
        put(z, "word/document.xml", doc);
        z.close();
    }

    static void writeXlsx(File f) throws Exception {
        String wb = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
                + "<workbook xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\""
                + " xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\">"
                + "<sheets><sheet name=\"الدرجات\" sheetId=\"1\" r:id=\"rId1\"/></sheets></workbook>";
        String rels = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
                + "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">"
                + "<Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet\""
                + " Target=\"worksheets/sheet1.xml\"/></Relationships>";
        String ss = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
                + "<sst xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\">"
                + "<si><t>الاسم</t></si><si><t>الدرجة</t></si><si><t>سامر</t></si></sst>";
        String sh = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
                + "<worksheet xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\"><sheetData>"
                + "<row r=\"1\"><c r=\"A1\" t=\"s\"><v>0</v></c><c r=\"B1\" t=\"s\"><v>1</v></c></row>"
                + "<row r=\"2\"><c r=\"A2\" t=\"inlineStr\"><is><t>محمد</t></is></c><c r=\"B2\"><v>12.5</v></c></row>"
                + "<row r=\"3\"><c r=\"A3\" t=\"s\"><v>2</v></c><c r=\"C3\" t=\"inlineStr\"><is><t>سامر</t></is></c></row>"
                + "</sheetData></worksheet>";
        ZipOutputStream z = new ZipOutputStream(new FileOutputStream(f));
        put(z, "xl/workbook.xml", wb);
        put(z, "xl/_rels/workbook.xml.rels", rels);
        put(z, "xl/sharedStrings.xml", ss);
        put(z, "xl/worksheets/sheet1.xml", sh);
        z.close();
    }

    static void put(ZipOutputStream z, String name, String body) throws Exception {
        z.putNextEntry(new ZipEntry(name));
        z.write(body.getBytes(Charset.forName("UTF-8")));
        z.closeEntry();
    }
}
