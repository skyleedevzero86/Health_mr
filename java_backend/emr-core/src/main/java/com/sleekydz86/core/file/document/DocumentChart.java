package com.sleekydz86.core.file.document;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.rendering.PDFRenderer;

import javax.imageio.ImageIO;
import javax.imageio.stream.ImageOutputStream;
import javax.imageio.stream.MemoryCacheImageOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.List;

public record DocumentChart(String barTitle, List<Bar> bars, String shareTitle, List<Segment> shares) implements DocumentPart {

    public static final List<String> COLORS = List.of("257de0", "f47230", "00b894", "f2a600", "ee7fac");
    public static final String OTHER_COLOR = "9aa5b1";

    static final double HEIGHT = 62;
    static final double GAP = 3;
    private static final int DOTS_PER_INCH = 200;

    public DocumentChart {
        bars = List.copyOf(bars);
        shares = List.copyOf(shares);
    }

    public record Segment(String name, long value, String color) {
    }

    public record Bar(String label, List<Segment> segments) {

        public Bar {
            segments = List.copyOf(segments);
        }

        long total() {
            return segments.stream().mapToLong(Segment::value).sum();
        }
    }

    @Override
    public double height(double width) {
        return GAP + HEIGHT;
    }

    byte[] png(double millimeters) throws IOException {
        float width = (float) millimeters * PdfPen.MILLIMETER;
        float height = (float) HEIGHT * PdfPen.MILLIMETER;
        ByteArrayOutputStream drawn = new ByteArrayOutputStream();
        try (PDDocument document = new PDDocument()) {
            PDPage page = new PDPage(new PDRectangle(width, height));
            document.addPage(page);
            PdfPen pen = new PdfPen(document);
            try (PDPageContentStream canvas = new PDPageContentStream(document, page)) {
                pen.use(canvas);
                ChartPainter.paint(pen, this, 0.5f, height - 0.5f, width - 1, height - 1);
            }
            document.save(drawn);
        }
        ByteArrayOutputStream png = new ByteArrayOutputStream();
        try (PDDocument document = Loader.loadPDF(drawn.toByteArray());
             ImageOutputStream out = new MemoryCacheImageOutputStream(png)) {
            ImageIO.write(new PDFRenderer(document).renderImageWithDPI(0, DOTS_PER_INCH), "png", out);
        }
        return png.toByteArray();
    }
}
