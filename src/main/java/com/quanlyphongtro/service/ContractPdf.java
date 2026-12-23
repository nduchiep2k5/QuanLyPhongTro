package com.quanlyphongtro.service;

import com.quanlyphongtro.exception.BusinessException;
import java.io.*;
import java.util.*;
import org.apache.pdfbox.pdmodel.*;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType0Font;

final class ContractPdf {
  private static final int SIZE = 10;
  private static final int ROWS = 46;

  private ContractPdf() {}

  static byte[] render(String text) {
    try (var doc = new PDDocument();
        var stream = ContractPdf.class.getResourceAsStream("/fonts/NotoSans-Regular.ttf");
        var output = new ByteArrayOutputStream()) {
      var font = PDType0Font.load(doc, stream);
      var lines = new ArrayList<String>();
      for (String line : text.replace("\t", "    ").split("\n", -1)) wrap(line, font, lines);
      for (int start = 0; start < lines.size(); start += ROWS) {
        var page = new PDPage(PDRectangle.A4);
        doc.addPage(page);
        try (var canvas = new PDPageContentStream(doc, page)) {
          canvas.beginText();
          canvas.setFont(font, SIZE);
          canvas.setLeading(16);
          canvas.newLineAtOffset(50, 790);
          for (int i = start; i < Math.min(start + ROWS, lines.size()); i++) {
            canvas.showText(lines.get(i));
            canvas.newLine();
          }
          canvas.endText();
          canvas.beginText();
          canvas.setFont(font, 9);
          canvas.newLineAtOffset(50, 32);
          canvas.showText("Trọ Việt   /   Hợp đồng thuê phòng      •      Trang " + doc.getNumberOfPages());
          canvas.endText();
        }
      }
      doc.save(output);
      return output.toByteArray();
    } catch (IOException | IllegalArgumentException ex) {
      throw new BusinessException("Không thể xuất PDF. Hãy kiểm tra phông chữ và ký tự trong hợp đồng.");
    }
  }

  private static void wrap(String line, PDType0Font font, List<String> lines) throws IOException {
    int start = 0;
    while (start < line.length()) {
      int end = start;
      int space = -1;
      float width = 0;
      while (end < line.length()) {
        int next = line.offsetByCodePoints(end, 1);
        width += font.getStringWidth(line.substring(end, next)) * SIZE / 1000;
        if (width > 490) break;
        if (line.charAt(end) == ' ') space = next;
        end = next;
      }
      if (end < line.length() && space > start) end = space;
      lines.add(line.substring(start, end));
      start = end;
    }
    if (line.isEmpty()) lines.add("");
  }
}
