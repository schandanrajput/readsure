package com.readsure.extract;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;

/** Turns an uploaded file into plain text when that is possible without a model. */
@Component
public class TextReader {

    public static boolean isImage(String contentType, String filename) {
        String n = filename == null ? "" : filename.toLowerCase();
        return (contentType != null && contentType.startsWith("image/")) || n.endsWith(".png") || n.endsWith(".jpg") || n.endsWith(".jpeg");
    }

    public static boolean isPdf(String contentType, String filename) {
        String n = filename == null ? "" : filename.toLowerCase();
        return "application/pdf".equals(contentType) || n.endsWith(".pdf");
    }

    public String read(String filename, String contentType, byte[] bytes) {
        if (isImage(contentType, filename)) {
            return "";
        }
        if (isPdf(contentType, filename)) {
            try (PDDocument doc = Loader.loadPDF(bytes)) {
                return new PDFTextStripper().getText(doc);
            } catch (Exception e) {
                return "";
            }
        }
        return new String(bytes, StandardCharsets.UTF_8);
    }
}
