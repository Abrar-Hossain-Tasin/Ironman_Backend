package com.ironman.service;

import com.ironman.config.ShopTime;
import com.ironman.dto.order.OrderItemResponse;
import com.ironman.dto.payment.PaymentState;
import com.ironman.dto.payment.Receipt;
import com.ironman.model.PaidWith;
import com.lowagie.text.Document;
import com.lowagie.text.Element;
import com.lowagie.text.Font;
import com.lowagie.text.Image;
import com.lowagie.text.PageSize;
import com.lowagie.text.Paragraph;
import com.lowagie.text.Phrase;
import com.lowagie.text.Rectangle;
import com.lowagie.text.pdf.BaseFont;
import com.lowagie.text.pdf.LayoutProcessor;
import com.lowagie.text.pdf.PdfContentByte;
import com.lowagie.text.pdf.PdfGState;
import com.lowagie.text.pdf.PdfPCell;
import com.lowagie.text.pdf.PdfPTable;
import com.lowagie.text.pdf.PdfPageEventHelper;
import com.lowagie.text.pdf.PdfWriter;
import jakarta.annotation.PostConstruct;
import java.awt.Color;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.function.UnaryOperator;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;

/** The receipt as a PDF, in the colours of the shop. */
@Slf4j
@Service
@RequiredArgsConstructor
public class ReceiptPdfService {
  private BaseFont plain;
  private BaseFont bold;

  private final Brand brand;
  private final Bangla bangla;

  /** Names can be in Bangla on an English receipt too, so there is one font for both. Java puts the Bangla letters together. */
  @PostConstruct
  void loadFonts() throws IOException {
    LayoutProcessor.enableKernLiga();
    // The letters lie in the file as they are drawn. With this the words behind them are in it too, for whoever copies or searches them
    LayoutProcessor.setWriteActualText();
    plain = font("NotoSansBengali_400Regular.ttf");
    bold = font("NotoSansBengali_700Bold.ttf");
  }

  private BaseFont font(String name) throws IOException {
    byte[] font = new ClassPathResource("fonts/" + name).getContentAsByteArray();
    // Java reads the letters from a file as long as the program runs, and inside the jar there is none
    Path copy = Files.createTempFile("receipt-", ".ttf");
    copy.toFile().deleteOnExit();
    Files.write(copy, font);
    return BaseFont.createFont(copy.toString(), BaseFont.IDENTITY_H, BaseFont.EMBEDDED, false, font, null);
  }

  private Font plain(float size, Color color) {
    return new Font(plain, size, Font.NORMAL, color);
  }

  private Font bold(float size, Color color) {
    return new Font(bold, size, Font.NORMAL, color);
  }

  public byte[] render(Receipt receipt) {
    Color accent = parseColor(brand.color(), new Color(0xF5, 0xA6, 0x23));
    UnaryOperator<String> say = english -> bangla.in(receipt.language(), english);
    Document document = new Document(PageSize.A4, 36, 36, 110, 70);
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    PdfWriter writer = PdfWriter.getInstance(document, out);
    writer.setPageEvent(new BrandedPageEvent(accent, receipt, say));
    document.open();
    addTitleBlock(document, receipt, say);
    addCustomerAndOrderBlock(document, receipt, say);
    addPaymentTable(document, receipt, accent, say);
    addThankYouBlock(document, receipt, say);
    document.close();
    return out.toByteArray();
  }

  // ── Sections ──────────────────────────────────────────────────────────────

  private void addTitleBlock(Document document, Receipt receipt, UnaryOperator<String> say) {
    Font titleFont = bold(16, Color.DARK_GRAY);
    Font metaFont = plain(10, Color.DARK_GRAY);
    Paragraph title = new Paragraph(say.apply("Receipt"), titleFont);
    title.setSpacingBefore(4f);
    title.setSpacingAfter(2f);
    document.add(title);
    Paragraph meta = new Paragraph(say.apply("Number " + receipt.number() + ", " + moment(receipt.issuedAt())), metaFont);
    document.add(meta);
    // The number stays, but a payment can come or fail later. So every copy says how old it is
    Paragraph copy = new Paragraph(say.apply("This copy is from " + moment(Instant.now()) + ". A newer copy replaces it."), plain(9, Color.GRAY));
    copy.setSpacingAfter(14f);
    document.add(copy);
  }

  private void addCustomerAndOrderBlock(Document document, Receipt receipt, UnaryOperator<String> say) {
    PdfPTable table = twoColumn();
    sectionHeader(table, say.apply("Customer and order"));
    row(table, say.apply("Customer"), safe(receipt.customer()));
    row(table, say.apply("Phone"), safe(receipt.phone()));
    if (receipt.email() != null) {
      row(table, say.apply("E-mail"), receipt.email());
    }
    row(table, say.apply("Order"), receipt.orderNumber());
    row(table, say.apply("Booked"), say.apply(moment(receipt.bookedAt())));
    row(table, say.apply("Address"), receipt.address());
    if (receipt.pickedUpAt() != null) {
      row(table, say.apply("Collected"), say.apply(moment(receipt.pickedUpAt())
          + (receipt.countedBy() == null ? "" : ", counted by " + receipt.countedBy() + ", agreed by " + receipt.agreedBy())));
      row(table, say.apply("Pieces"), receipt.bagNumber() == null ? String.valueOf(receipt.pieces())
          : say.apply(receipt.pieces() + (receipt.pieces() == 1 ? " piece" : " pieces") + " in bag " + receipt.bagNumber()));
    }
    if (receipt.deliveredAt() != null) {
      row(table, say.apply("Delivered"), say.apply(moment(receipt.deliveredAt()) + ", by " + receipt.broughtBy() + " to " + receipt.receivedBy()));
    }
    document.add(table);
  }

  private void addPaymentTable(Document document, Receipt receipt, Color accent, UnaryOperator<String> say) {
    Font headerFont = bold(10, Color.WHITE);
    Font cellFont = plain(10, Color.DARK_GRAY);
    PdfPTable table = new PdfPTable(new float[]{4.5f, 1.5f, 2f, 2f});
    table.setWidthPercentage(100);
    table.setSpacingBefore(14f);
    table.setSpacingAfter(10f);
    addHeaderCell(table, say.apply("Description"), headerFont, accent);
    addHeaderCell(table, say.apply("Pieces"), headerFont, accent);
    addHeaderCell(table, say.apply("Price (BDT)"), headerFont, accent);
    addHeaderCell(table, say.apply("Amount (BDT)"), headerFont, accent);
    for (OrderItemResponse line : receipt.lines()) {
      addBodyCell(table, say.apply(line.clothingTypeName() + ", " + line.serviceCategoryName()), cellFont, Element.ALIGN_LEFT);
      addBodyCell(table, String.valueOf(line.pieces() == null ? line.quantity() : line.pieces()), cellFont, Element.ALIGN_CENTER);
      addBodyCell(table, format(line.unitPrice()), cellFont, Element.ALIGN_RIGHT);
      // "5 x 20 = 80" adds up for nobody: the full price, and in a line of its own what the shop does not charge
      boolean isLess = line.lessPieces() != null && line.lessPieces() > 0;
      addBodyCell(table, format(isLess ? line.fullPrice() : line.subtotal()), cellFont, Element.ALIGN_RIGHT);
      if (isLess) {
        addBodyCell(table, say.apply(lessText(line)), plain(9, Color.DARK_GRAY), Element.ALIGN_LEFT);
        addBodyCell(table, String.valueOf(line.lessPieces()), cellFont, Element.ALIGN_CENTER);
        addBodyCell(table, "", cellFont, Element.ALIGN_RIGHT);
        addBodyCell(table, "-" + format(line.fullPrice().subtract(line.subtotal())), cellFont, Element.ALIGN_RIGHT);
      }
    }
    summaryRow(table, say.apply("Work"), format(receipt.services()), cellFont);
    summaryRow(table, say.apply("Pickup and return"), format(receipt.deliveryCharge()), cellFont);
    optionalRow(table, say.apply("Extra trips"), receipt.extraTrips(), "", cellFont);
    optionalRow(table, say.apply("Back on the same day"), receipt.sameDay(), "", cellFont);
    optionalRow(table, say.apply("Discount"), receipt.discount(), "-", cellFont);
    optionalRow(table, say.apply("Credit"), receipt.credit(), "-", cellFont);
    totalRow(table, say.apply("TOTAL (BDT)"), format(receipt.total()), accent);
    receipt.payments().forEach(payment -> summaryRow(table, say.apply((payment.method() == PaidWith.cash ? "Cash" : "bKash " + payment.transactionId())
        + ", " + moment(payment.collectedAt()) + ", from " + payment.paidBy()
        + switch (payment.state()) {
          case to_check -> ", not checked yet";
          case not_found -> ", not found, so it does not count";
          default -> "";
        }), format(payment.amount()), cellFont));
    optionalRow(table, say.apply("Given back"), receipt.money().refunded(), "-", cellFont);
    // What nobody has looked up yet is no money that the shop has
    BigDecimal due = receipt.money().due().add(receipt.money().notChecked());
    totalRow(table, say.apply(due.signum() < 0 ? "YOU GET BACK (BDT)" : receipt.money().notChecked().signum() > 0 ? "DUE UNTIL BKASH IS CHECKED (BDT)" : "STILL DUE (BDT)"), format(due.abs()), accent);
    document.add(table);
  }

  /** "1 of them: The shop pays for this piece, so the work costs nothing" */
  static String lessText(OrderItemResponse line) {
    return line.lessReason() == null ? line.lessPieces() + " of them cost less" : line.lessPieces() + " of them: " + line.lessReason();
  }

  private void addThankYouBlock(Document document, Receipt receipt, UnaryOperator<String> say) {
    Font thanksFont = plain(11, Color.DARK_GRAY);
    Font fine = plain(8, Color.GRAY);
    Paragraph thanks = new Paragraph(say.apply("Thank you for choosing " + brand.name() + "."), thanksFont);
    thanks.setSpacingBefore(16f);
    thanks.setAlignment(Element.ALIGN_CENTER);
    document.add(thanks);
    Paragraph terms = new Paragraph(say.apply("This receipt is valid without a signature."
        + (receipt.shopPhone() == null ? "" : " A question? Please call " + receipt.shopPhone() + ".")), fine);
    terms.setAlignment(Element.ALIGN_CENTER);
    terms.setSpacingBefore(4f);
    document.add(terms);
  }

  // ── Page event: header bar, footer bar, logo, watermark ───────────────────

  private class BrandedPageEvent extends PdfPageEventHelper {
    private final Color accent;
    private final Receipt receipt;
    private final UnaryOperator<String> say;

    BrandedPageEvent(Color accent, Receipt receipt, UnaryOperator<String> say) {
      this.accent = accent;
      this.receipt = receipt;
      this.say = say;
    }

    @Override
    public void onEndPage(PdfWriter writer, Document document) {
      PdfContentByte cb = writer.getDirectContent();
      Rectangle page = document.getPageSize();

      cb.saveState();
      cb.setColorFill(accent);
      cb.rectangle(0, page.getTop() - 70, page.getWidth(), 70);
      cb.fill();
      cb.restoreState();

      cb.saveState();
      cb.setColorFill(accent);
      cb.rectangle(0, 0, page.getWidth(), 32);
      cb.fill();
      cb.restoreState();

      Font brandFont = bold(18, Color.WHITE);
      Font taglineFont = plain(9, Color.WHITE);
      Phrase shopName = new Phrase(safe(brand.name(receipt.language())), brandFont);
      com.lowagie.text.pdf.ColumnText.showTextAligned(
          cb, Element.ALIGN_LEFT, shopName,
          document.leftMargin() + 60, page.getTop() - 35, 0);
      if (brand.tagline() != null && !brand.tagline().isBlank()) {
        com.lowagie.text.pdf.ColumnText.showTextAligned(
            cb, Element.ALIGN_LEFT, new Phrase(say.apply(brand.tagline()), taglineFont),
            document.leftMargin() + 60, page.getTop() - 50, 0);
      }

      drawLogo(cb, page, document);

      Font footerFont = plain(8, Color.WHITE);
      String footer = Stream.of(brand.address(), receipt.shopPhone(), receipt.shopEmail(), brand.websiteToRead())
          .filter(line -> line != null && !line.isBlank()).collect(Collectors.joining(" • "));
      com.lowagie.text.pdf.ColumnText.showTextAligned(
          cb, Element.ALIGN_CENTER, new Phrase(footer, footerFont),
          page.getWidth() / 2f, 12, 0);

      if (receipt.isPaid()) {
        drawPaidWatermark(cb, page);
      }
    }

    private void drawLogo(PdfContentByte cb, Rectangle page, Document document) {
      String url = brand.logoUrl();
      var uploaded = brand.logo();
      if (uploaded.isEmpty() && (url == null || url.isBlank())) {
        return;
      }
      try {
        Image logo = uploaded.isPresent() ? Image.getInstance(uploaded.get()) : Image.getInstance(new java.net.URL(url));
        logo.scaleToFit(48, 48);
        logo.setAbsolutePosition(
            document.leftMargin(), page.getTop() - 60);
        cb.addImage(logo);
      } catch (Exception ex) {
        log.warn("The logo is missing on a receipt: {}", ex.getMessage());
      }
    }

    private void drawPaidWatermark(PdfContentByte cb, Rectangle page) {
      cb.saveState();
      PdfGState gs = new PdfGState();
      gs.setFillOpacity(0.18f);
      cb.setGState(gs);
      Font watermarkFont = bold(120, new Color(0x2E, 0x8B, 0x57));
      Phrase watermark = new Phrase(say.apply("PAID"), watermarkFont);
      com.lowagie.text.pdf.ColumnText.showTextAligned(
          cb, Element.ALIGN_CENTER, watermark,
          page.getWidth() / 2f, page.getHeight() / 2f - 60, 30);
      cb.restoreState();
    }
  }

  // ── Helpers ───────────────────────────────────────────────────────────────

  private PdfPTable twoColumn() {
    PdfPTable table = new PdfPTable(new float[]{2f, 5f});
    table.setWidthPercentage(100);
    table.setSpacingBefore(6f);
    table.setSpacingAfter(2f);
    return table;
  }

  private void sectionHeader(PdfPTable table, String text) {
    Font font = bold(11, Color.DARK_GRAY);
    PdfPCell cell = new PdfPCell(new Phrase(text, font));
    cell.setColspan(2);
    cell.setBorder(Rectangle.BOTTOM);
    cell.setBorderColor(new Color(0xCC, 0xCC, 0xCC));
    cell.setBorderWidthBottom(0.8f);
    cell.setPaddingTop(8f);
    cell.setPaddingBottom(4f);
    table.addCell(cell);
  }

  private void row(PdfPTable table, String label, String value) {
    Font labelFont = bold(9, Color.GRAY);
    Font valueFont = plain(10, Color.DARK_GRAY);
    PdfPCell labelCell = new PdfPCell(new Phrase(label, labelFont));
    PdfPCell valueCell = new PdfPCell(new Phrase(value == null ? "—" : value, valueFont));
    labelCell.setBorder(Rectangle.NO_BORDER);
    valueCell.setBorder(Rectangle.NO_BORDER);
    labelCell.setPaddingTop(3f);
    valueCell.setPaddingTop(3f);
    table.addCell(labelCell);
    table.addCell(valueCell);
  }

  private void addHeaderCell(PdfPTable table, String text, Font font, Color accent) {
    PdfPCell cell = new PdfPCell(new Phrase(text, font));
    cell.setBackgroundColor(accent);
    cell.setHorizontalAlignment(Element.ALIGN_CENTER);
    cell.setPadding(6f);
    cell.setBorderColor(accent);
    table.addCell(cell);
  }

  private void addBodyCell(PdfPTable table, String text, Font font, int align) {
    PdfPCell cell = new PdfPCell(new Phrase(text, font));
    cell.setHorizontalAlignment(align);
    cell.setPadding(5f);
    cell.setBorderColor(new Color(0xE0, 0xE0, 0xE0));
    table.addCell(cell);
  }

  private void summaryRow(PdfPTable table, String label, String value, Font font) {
    PdfPCell labelCell = new PdfPCell(new Phrase(label, font));
    labelCell.setColspan(3);
    labelCell.setHorizontalAlignment(Element.ALIGN_RIGHT);
    labelCell.setPadding(5f);
    labelCell.setBorderColor(new Color(0xE0, 0xE0, 0xE0));
    PdfPCell valueCell = new PdfPCell(new Phrase(value, font));
    valueCell.setHorizontalAlignment(Element.ALIGN_RIGHT);
    valueCell.setPadding(5f);
    valueCell.setBorderColor(new Color(0xE0, 0xE0, 0xE0));
    table.addCell(labelCell);
    table.addCell(valueCell);
  }

  private void totalRow(PdfPTable table, String label, String value, Color accent) {
    PdfPCell labelCell = new PdfPCell();
    labelCell.setColspan(3);
    labelCell.setHorizontalAlignment(Element.ALIGN_RIGHT);
    labelCell.setBackgroundColor(accent);
    labelCell.setPadding(7f);
    labelCell.setBorderColor(accent);
    Font white = bold(11, Color.WHITE);
    labelCell.setPhrase(new Phrase(label, white));
    PdfPCell valueCell = new PdfPCell(new Phrase(value, white));
    valueCell.setBackgroundColor(accent);
    valueCell.setHorizontalAlignment(Element.ALIGN_RIGHT);
    valueCell.setPadding(7f);
    valueCell.setBorderColor(accent);
    table.addCell(labelCell);
    table.addCell(valueCell);
  }

  private void optionalRow(PdfPTable table, String label, BigDecimal amount, String sign, Font font) {
    if (amount.signum() != 0) {
      summaryRow(table, label, sign + format(amount), font);
    }
  }

  private static String moment(Instant when) {
    return ShopTime.textWithTime(when);
  }

  private static Color parseColor(String hex, Color fallback) {
    if (hex == null || hex.isBlank()) {
      return fallback;
    }
    String s = hex.trim();
    if (s.startsWith("#")) {
      s = s.substring(1);
    }
    try {
      return new Color(Integer.parseInt(s, 16));
    } catch (NumberFormatException ex) {
      return fallback;
    }
  }

  private static String format(BigDecimal value) {
    return (value == null ? BigDecimal.ZERO : value).setScale(2, java.math.RoundingMode.HALF_UP)
        .toPlainString();
  }

  private static String safe(String value) {
    return (value == null || value.isBlank()) ? "—" : value;
  }
}
