import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;

/**
 * Generates the test invoices in samples/ as real PDF files, with no libraries.
 * Run: java tools/SampleMaker.java   (Java 11+ single-file launch)
 * The matching ground truth (what a perfect reader should return) lives in samples/demo/*.json.
 */
public class SampleMaker {
    // ---- tiny PDF writer ----
    static class Page {
        final StringBuilder c = new StringBuilder();
        double angle = 0, gray = 0;

        Page text(double x, double y, int size, String font, String s) {
            double r = Math.toRadians(angle), cos = Math.cos(r), sin = Math.sin(r);
            c.append(String.format(java.util.Locale.ROOT, "BT %.2f g /%s %d Tf %.4f %.4f %.4f %.4f %.1f %.1f Tm (%s) Tj ET%n",
                gray, font, size, cos, sin, -sin, cos, x, y, esc(s)));
            return this;
        }
        Page t(double x, double y, String s) { return text(x, y, 10, "F1", s); }
        Page b(double x, double y, String s) { return text(x, y, 10, "F2", s); }
        Page line(double x1, double y1, double x2, double y2) {
            c.append(String.format(java.util.Locale.ROOT, "%.2f G 0.8 w %.1f %.1f m %.1f %.1f l S%n", gray, x1, y1, x2, y2));
            return this;
        }
        static String esc(String s) { return s.replace("\\", "\\\\").replace("(", "\\(").replace(")", "\\)"); }
    }

    /** Writes one or more pages. Text is encoded as Windows-1252 so both £ and € print. */
    static void write(Path out, Page... pages) throws Exception {
        java.nio.charset.Charset cp1252 = java.nio.charset.Charset.forName("windows-1252");
        List<Object> objs = new ArrayList<>();   // String = dictionary, byte[] = content stream
        objs.add("<< /Type /Catalog /Pages 2 0 R >>");
        StringBuilder kids = new StringBuilder();
        for (int k = 0; k < pages.length; k++) kids.append(7 + 2 * k).append(" 0 R ");
        objs.add("<< /Type /Pages /Kids [" + kids + "] /Count " + pages.length + " >>");
        objs.add(font("Helvetica"));
        objs.add(font("Helvetica-Bold"));
        objs.add(font("Times-Italic"));
        objs.add(font("Courier"));
        for (int k = 0; k < pages.length; k++) {
            objs.add("<< /Type /Page /Parent 2 0 R /MediaBox [0 0 595 842] /Contents " + (8 + 2 * k) + " 0 R "
                + "/Resources << /Font << /F1 3 0 R /F2 4 0 R /F3 5 0 R /F4 6 0 R >> >> >>");
            objs.add(pages[k].c.toString().getBytes(cp1252));
        }

        ByteArrayOutputStream b = new ByteArrayOutputStream();
        b.write("%PDF-1.4\n".getBytes(StandardCharsets.ISO_8859_1));
        long[] offs = new long[objs.size()];
        for (int i = 0; i < objs.size(); i++) {
            offs[i] = b.size();
            b.write(((i + 1) + " 0 obj\n").getBytes(StandardCharsets.ISO_8859_1));
            if (objs.get(i) instanceof byte[]) {
                byte[] content = (byte[]) objs.get(i);
                b.write(("<< /Length " + content.length + " >>\nstream\n").getBytes(StandardCharsets.ISO_8859_1));
                b.write(content);
                b.write("\nendstream".getBytes(StandardCharsets.ISO_8859_1));
            } else {
                b.write(((String) objs.get(i)).getBytes(StandardCharsets.ISO_8859_1));
            }
            b.write("\nendobj\n".getBytes(StandardCharsets.ISO_8859_1));
        }
        long xref = b.size();
        StringBuilder x = new StringBuilder("xref\n0 " + (objs.size() + 1) + "\n0000000000 65535 f \n");
        for (long o : offs) x.append(String.format("%010d 00000 n \n", o));
        x.append("trailer\n<< /Size ").append(objs.size() + 1).append(" /Root 1 0 R >>\nstartxref\n").append(xref).append("\n%%EOF\n");
        b.write(x.toString().getBytes(StandardCharsets.ISO_8859_1));
        Files.write(out, b.toByteArray());
    }

    static String font(String name) { return "<< /Type /Font /Subtype /Type1 /BaseFont /" + name + " /Encoding /WinAnsiEncoding >>"; }

    // ---- shared layout ----
    static Page header(Page p, String vendor, String addr, String vat, String title) {
        p.text(50, 780, 18, "F2", vendor).t(50, 762, addr);
        if (vat != null) p.t(50, 748, "VAT Reg No: " + vat);
        p.text(420, 780, 16, "F2", title);
        p.t(50, 700, "Bill to: Accounts Payable, Northgate City Council, Civic Centre, NG1 1AA");
        return p;
    }

    static double table(Page p, double y, String[][] rows) {
        p.b(50, y, "Description").b(330, y, "Qty").b(390, y, "Unit price").b(480, y, "Amount");
        p.line(50, y - 4, 545, y - 4);
        y -= 18;
        for (String[] r : rows) { p.t(50, y, r[0]).t(330, y, r[1]).t(390, y, r[2]).t(480, y, r[3]); y -= 16; }
        p.line(50, y + 10, 545, y + 10);
        return y - 6;
    }

    public static void main(String[] a) throws Exception {
        Path dir = Paths.get(a.length > 0 ? a[0] : "samples");
        Files.createDirectories(dir);

        // 01 clean, typed, everything adds up
        Page p = header(new Page(), "Office Supplies Ltd", "12 Mill Lane, Leeds LS1 4AB", "GB 123 4567 89", "INVOICE");
        p.t(380, 740, "Invoice No: INV-10421").t(380, 726, "Date: 03/11/2026").t(380, 712, "Due: 03/12/2026").t(380, 698, "PO: PO-55821");
        double y = table(p, 660, new String[][]{
            {"A4 copier paper, 5 ream box", "20", "£4.50", "£90.00"},
            {"Ballpoint pens, black, box of 50", "10", "£2.40", "£24.00"},
            {"Toner cartridge HP 26A", "2", "£68.00", "£136.00"}});
        p.t(390, y, "Subtotal").t(480, y, "£250.00").t(390, y - 16, "VAT @ 20%").t(480, y - 16, "£50.00")
            .b(390, y - 34, "TOTAL DUE").b(480, y - 34, "£300.00");
        p.t(50, 120, "Pay by BACS: Office Supplies Ltd  Sort code 20-00-00  Account 12345678");
        write(dir.resolve("01_clean_stationery.pdf"), p);

        // 02 "scan": skewed, faint grey, typewriter font, UK numeric date
        p = new Page(); p.angle = 1.6; p.gray = 0.35;
        p.text(60, 770, 16, "F4", "GREENWAY GROUNDS LTD").text(60, 754, 9, "F4", "Unit 4, Riverside Ind. Est., Hull HU2 8QP   VAT GB 987 6543 21");
        p.text(60, 712, 10, "F4", "INVOICE  No. GG/2026/118          Date 14/11/2026     Terms: 30 days");
        p.text(60, 696, 10, "F4", "Customer: Northgate City Council - Parks Dept    Order ref: PO-55902");
        p.text(60, 660, 10, "F4", "Grass cutting - Victoria Park (visits)     12  @  85.00     1,020.00");
        p.text(60, 644, 10, "F4", "Hedge reduction - Elm Rd verge              1  @ 340.00       340.00");
        p.text(300, 610, 10, "F4", "Net            1,360.00").text(300, 595, 10, "F4", "VAT 20%          272.00");
        p.text(300, 578, 11, "F4", "TOTAL GBP      1,632.00");
        p.text(60, 520, 9, "F4", "Bank: Greenway Grounds Ltd  40-11-22  acc 55667788");
        p.angle = 0; p.gray = 0.55; p.text(380, 640, 22, "F2", "RECEIVED 18 NOV");
        write(dir.resolve("02_scanned_grounds_maintenance.pdf"), p);

        // 03 printed total is wrong (575 + 115 = 690, printed 700)
        p = header(new Page(), "Bright Lights Electrical", "8 Station Rd, York YO1 6HD", "GB 555 1212 34", "TAX INVOICE");
        p.t(380, 740, "Invoice No: BL-7781").t(380, 726, "Date: 20 November 2026").t(380, 712, "Payment due: 20 December 2026");
        y = table(p, 660, new String[][]{
            {"LED panel replacement, Library 1st floor", "4", "£120.00", "£480.00"},
            {"Call-out charge", "1", "£95.00", "£95.00"}});
        p.t(390, y, "Net").t(480, y, "£575.00").t(390, y - 16, "VAT 20%").t(480, y - 16, "£115.00")
            .b(390, y - 34, "Total").b(480, y - 34, "£700.00");
        write(dir.resolve("03_arithmetic_error.pdf"), p);

        // 04 same invoice as 01, resent with a different layout and name spelling
        p = header(new Page(), "OFFICE SUPPLIES LIMITED", "12 Mill Lane, Leeds LS1 4AB", "GB123456789", "INVOICE (COPY)");
        p.t(380, 740, "Inv no.: INV 10421").t(380, 726, "Invoice date: 3 Nov 2026").t(380, 712, "Your PO: PO-55821");
        y = table(p, 660, new String[][]{
            {"Copier paper A4 (box)", "20", "4.50", "90.00"},
            {"Pens black (box 50)", "10", "2.40", "24.00"},
            {"Toner HP 26A", "2", "68.00", "136.00"}});
        p.t(390, y, "Goods").t(480, y, "250.00").t(390, y - 16, "VAT").t(480, y - 16, "50.00").b(390, y - 34, "Balance").b(480, y - 34, "300.00");
        p.text(50, 160, 11, "F2", "REMINDER: payment now overdue - please pay immediately");
        p.t(50, 120, "Sort code 20-00-00  Account 12345678");
        write(dir.resolve("04_duplicate_of_01.pdf"), p);

        // 05 typed total struck through and overwritten by hand
        p = header(new Page(), "City Catering Co", "3 Market St, Northgate NG2 3CD", "GB 777 8888 99", "INVOICE");
        p.t(380, 740, "Invoice No: CC-2231").t(380, 726, "Date: 28/11/2026").t(380, 712, "Due: 28/12/2026");
        y = table(p, 660, new String[][]{
            {"Civic reception buffet, 85 covers", "1", "£1,208.33", "£1,208.33"}});
        p.t(390, y, "Subtotal").t(480, y, "£1,208.33").t(390, y - 16, "VAT 20%").t(480, y - 16, "£241.67")
            .b(390, y - 34, "TOTAL").b(480, y - 34, "£1,450.00");
        p.line(476, y - 31, 540, y - 31);
        p.angle = 6; p.text(470, y - 58, 16, "F3", "£1,540.00");
        p.angle = -3; p.text(380, y - 78, 11, "F3", "extra staff - J.");
        write(dir.resolve("05_handwritten_amendment.pdf"), p);

        // 06 credit note, not an invoice
        p = header(new Page(), "Office Supplies Ltd", "12 Mill Lane, Leeds LS1 4AB", "GB 123 4567 89", "CREDIT NOTE");
        p.t(380, 740, "Credit Note: CN-0098").t(380, 726, "Date: 25/11/2026").t(380, 712, "Against invoice: INV-10421");
        y = table(p, 660, new String[][]{{"Returned: ballpoint pens, box of 50", "10", "£-2.00", "£-20.00"}});
        p.t(390, y, "Subtotal").t(480, y, "£-20.00").t(390, y - 16, "VAT @ 20%").t(480, y - 16, "£-4.00")
            .b(390, y - 34, "CREDIT").b(480, y - 34, "£-24.00");
        write(dir.resolve("06_credit_note.pdf"), p);

        // 07 known supplier, new bank details, high value
        p = header(new Page(), "Greenway Grounds Ltd", "Unit 4, Riverside Ind. Est., Hull HU2 8QP", "GB 987 6543 21", "INVOICE");
        p.t(380, 740, "Invoice No: GG/2026/131").t(380, 726, "Date: 01/12/2026").t(380, 712, "Due: 31/12/2026").t(380, 698, "PO: PO-56010");
        y = table(p, 660, new String[][]{{"Tree works, Cemetery Rd (fixed price)", "1", "£13,000.00", "£13,000.00"}});
        p.t(390, y, "Subtotal").t(480, y, "£13,000.00").t(390, y - 16, "VAT @ 20%").t(480, y - 16, "£2,600.00")
            .b(390, y - 34, "TOTAL").b(480, y - 34, "£15,600.00");
        p.b(50, 150, "PLEASE NOTE OUR NEW BANK DETAILS:");
        p.t(50, 134, "Greenway Grounds Ltd  Sort code 09-01-28  Account 31415926");
        write(dir.resolve("07_bank_details_changed.pdf"), p);

        // 08 phone photo (JPEG): tilted paper on a desk, uneven lighting, sensor noise
        phonePhoto(dir.resolve("08_phone_photo.jpg"));

        // 09 multi-page: line items run onto page 2, totals only on page 2
        Page p1 = header(new Page(), "Northern Print Services Ltd", "40 Canal Wharf, Leeds LS11 5PZ", "GB 314 1592 65", "INVOICE");
        p1.t(380, 740, "Invoice No: NPS-3390").t(380, 726, "Date: 18/11/2026").t(380, 712, "Due: 18/12/2026").t(380, 698, "PO: PO-55977");
        table(p1, 660, new String[][]{
            {"A5 leaflets, recycling campaign", "5000", "£0.04", "£200.00"},
            {"A3 posters, recycling campaign", "200", "£0.85", "£170.00"},
            {"Business cards, Parks team", "2000", "£0.03", "£60.00"},
            {"Pull-up banner 2m", "2", "£45.00", "£90.00"},
            {"Booklets 24pp, Council Tax guide", "300", "£1.20", "£360.00"},
            {"DL envelopes, printed", "1000", "£0.05", "£50.00"}});
        p1.text(50, 80, 9, "F1", "Continued on page 2").text(480, 40, 9, "F1", "Page 1 of 2");
        Page p2 = new Page();
        p2.text(50, 790, 12, "F2", "Northern Print Services Ltd").t(50, 774, "Invoice NPS-3390 (continued)");
        y = table(p2, 730, new String[][]{
            {"Design work (hours)", "6", "£35.00", "£210.00"},
            {"Delivery to Civic Centre", "1", "£25.00", "£25.00"}});
        p2.t(390, y, "Subtotal").t(480, y, "£1,165.00").t(390, y - 16, "VAT @ 20%").t(480, y - 16, "£233.00")
            .b(390, y - 34, "TOTAL DUE").b(480, y - 34, "£1,398.00");
        p2.t(50, 120, "BACS: Northern Print Services Ltd  Sort code 60-83-71  Account 70707070");
        p2.text(480, 40, 9, "F1", "Page 2 of 2");
        write(dir.resolve("09_multi_page.pdf"), p1, p2);

        // 10 foreign currency: Irish supplier, euros, Irish VAT rate
        p = header(new Page(), "Atlantic Software Ltd", "Block C, Grand Canal Quay, Dublin 2, Ireland", "IE 9876543W", "INVOICE");
        p.t(380, 740, "Invoice No: AS-2026-044").t(380, 726, "Date: 21/11/2026").t(380, 712, "Due: 21/12/2026").t(380, 698, "PO: PO-55990");
        y = table(p, 660, new String[][]{{"Room booking software licence, annual (seats)", "25", "€40.00", "€1,000.00"}});
        p.t(390, y, "Subtotal").t(480, y, "€1,000.00").t(390, y - 16, "VAT @ 23%").t(480, y - 16, "€230.00")
            .b(390, y - 34, "TOTAL EUR").b(480, y - 34, "€1,230.00");
        p.t(50, 120, "Pay to IBAN IE29 AIBK 9311 5212 3456 78  BIC AIBKIE2D");
        write(dir.resolve("10_foreign_currency.pdf"), p);

        // 11 missing key details: no invoice number and no date
        p = new Page();
        p.text(50, 780, 18, "F2", "Riverside Cleaning").t(50, 762, "07700 900123  riverside.cleaning@example.com");
        p.text(420, 780, 16, "F2", "INVOICE");
        p.t(50, 700, "To: Northgate City Council, Civic Centre");
        y = table(p, 660, new String[][]{{"Office cleaning, Civic Centre annexe, November", "1", "£480.00", "£480.00"}});
        p.b(390, y, "Total").b(480, y, "£480.00");
        p.t(50, 200, "Not VAT registered. Thanks!");
        p.t(50, 120, "Bank: Riverside Cleaning  Sort code 11-22-33  Account 44556677");
        write(dir.resolve("11_missing_details.pdf"), p);

        System.out.println("Wrote 11 sample invoices to " + dir.toAbsolutePath());
    }

    /** Draws an invoice as if photographed on a desk with a phone. */
    static void phonePhoto(Path out) throws Exception {
        int w = 1000, h = 1400;
        java.awt.image.BufferedImage img = new java.awt.image.BufferedImage(w, h, java.awt.image.BufferedImage.TYPE_INT_RGB);
        java.awt.Graphics2D g = img.createGraphics();
        g.setRenderingHint(java.awt.RenderingHints.KEY_TEXT_ANTIALIASING, java.awt.RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setColor(new java.awt.Color(92, 74, 60));            // wooden desk
        g.fillRect(0, 0, w, h);
        g.rotate(Math.toRadians(-4.5), w / 2.0, h / 2.0);
        g.setColor(new java.awt.Color(238, 236, 228));         // off-white paper
        g.fillRect(110, 90, 800, 1180);
        g.setColor(new java.awt.Color(40, 40, 45));
        java.awt.Font sans = new java.awt.Font(java.awt.Font.SANS_SERIF, java.awt.Font.PLAIN, 19);
        java.awt.Font bold = sans.deriveFont(java.awt.Font.BOLD);
        int x = 160, yy = 180;
        g.setFont(bold.deriveFont(34f)); g.drawString("Hillside Hardware", x, yy);
        g.setFont(sans); g.drawString("14 Quarry Rd, Northgate NG5 2TT   VAT GB 246 8101 21", x, yy += 34);
        g.setFont(bold.deriveFont(26f)); g.drawString("INVOICE  HH-5521", x, yy += 80);
        g.setFont(sans); g.drawString("Date: 26 Nov 2026        Order: PO-56002", x, yy += 34);
        g.drawString("Deliver to: Northgate City Council, Depot, Mill Rd", x, yy += 28);
        g.setFont(bold); g.drawString("Item", x, yy += 70); g.drawString("Qty", x + 380, yy);
        g.drawString("Each", x + 470, yy); g.drawString("Total", x + 600, yy);
        g.drawLine(x, yy + 8, x + 700, yy + 8);
        g.setFont(sans);
        g.drawString("Padlock, 50mm brass", x, yy += 40); g.drawString("6", x + 390, yy);
        g.drawString("£12.50", x + 470, yy); g.drawString("£75.00", x + 600, yy);
        g.drawString("Security chain 1.5m", x, yy += 34); g.drawString("2", x + 390, yy);
        g.drawString("£18.75", x + 470, yy); g.drawString("£37.50", x + 600, yy);
        g.drawLine(x, yy + 14, x + 700, yy + 14);
        g.drawString("Subtotal", x + 440, yy += 50); g.drawString("£112.50", x + 600, yy);
        g.drawString("VAT 20%", x + 440, yy += 32); g.drawString("£22.50", x + 600, yy);
        g.setFont(bold.deriveFont(22f)); g.drawString("TOTAL", x + 440, yy += 40); g.drawString("£135.00", x + 600, yy);
        g.setFont(sans); g.drawString("Bank: Hillside Hardware  30-90-12  22113344", x, yy += 110);
        g.dispose();
        // Uneven light: a shadow falling across the lower right (where the total is), plus noise.
        java.util.Random rnd = new java.util.Random(42);
        for (int py = 0; py < h; py++) {
            for (int px = 0; px < w; px++) {
                int rgb = img.getRGB(px, py);
                double shade = 1.0 - 0.45 * Math.max(0, Math.min(1, (px + py - 1300) / 700.0));
                int n = (int) (rnd.nextGaussian() * 9);
                int r = clamp((int) (((rgb >> 16) & 255) * shade) + n);
                int gg = clamp((int) (((rgb >> 8) & 255) * shade) + n);
                int bb = clamp((int) ((rgb & 255) * shade * 0.97) + n);
                img.setRGB(px, py, (r << 16) | (gg << 8) | bb);
            }
        }
        javax.imageio.ImageIO.write(img, "jpg", out.toFile());
    }

    static int clamp(int v) { return Math.max(0, Math.min(255, v)); }
}
