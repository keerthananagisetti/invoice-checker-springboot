package com.council.invoice.service;

import com.council.invoice.model.Invoice;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.rendering.ImageType;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Extracts invoices locally with an Ollama vision model; documents stay on this machine. */
public class OllamaExtractor implements Extractor {
    private static final String PROMPT = ClaudeExtractor.PROMPT
            + "\nReturn only the JSON object matching the supplied schema. Read every page and every line item.";

    private final RestClient http;
    private final ObjectMapper mapper;
    private final String model;

    public OllamaExtractor(RestClient.Builder builder, ObjectMapper mapper, String baseUrl, String model) {
        this.mapper = mapper;
        this.model = model;
        this.http = builder.baseUrl(baseUrl).build();
    }

    @Override
    public String name() {
        return "ollama:" + model;
    }

    @Override
    public Invoice extract(byte[] file, String mediaType, String filename) {
        try {
            List<String> images = mediaType.equals("application/pdf") ? pdfPages(file) : image(file);
            Map<String, Object> message = new LinkedHashMap<>();
            message.put("role", "user");
            message.put("content", PROMPT);
            message.put("images", images);

            Map<String, Object> body = new LinkedHashMap<>();
            body.put("model", model);
            body.put("stream", false);
            body.put("format", mapper.readTree(ClaudeExtractor.SCHEMA));
            body.put("messages", List.of(message));
            body.put("options", Map.of("temperature", 0, "num_predict", 4096));

            JsonNode response = http.post()
                    .uri("/api/chat")
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(body)
                    .retrieve()
                    .body(JsonNode.class);
            String content = response == null ? null : response.path("message").path("content").asText(null);
            if (content == null || content.isBlank()) {
                throw new IllegalStateException("Ollama returned no structured invoice result.");
            }
            return mapper.treeToValue(mapper.readTree(content), Invoice.class);
        } catch (RestClientResponseException e) {
            throw new IllegalStateException("Local Ollama request failed with HTTP "
                    + e.getStatusCode().value() + ": " + e.getResponseBodyAsString(), e);
        } catch (IllegalStateException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalStateException("Could not extract invoice with the local Ollama model.", e);
        }
    }

    private List<String> pdfPages(byte[] file) throws Exception {
        List<String> pages = new ArrayList<>();
        try (PDDocument document = Loader.loadPDF(file)) {
            PDFRenderer renderer = new PDFRenderer(document);
            for (int page = 0; page < document.getNumberOfPages(); page++) {
                BufferedImage rendered = renderer.renderImageWithDPI(page, 150, ImageType.RGB);
                pages.add(encodeJpeg(rendered));
            }
        }
        return pages;
    }

    private List<String> image(byte[] file) throws Exception {
        BufferedImage decoded = ImageIO.read(new java.io.ByteArrayInputStream(file));
        if (decoded == null) throw new IllegalArgumentException("The uploaded image could not be decoded.");
        return List.of(encodeJpeg(decoded));
    }

    private String encodeJpeg(BufferedImage image) throws Exception {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        if (!ImageIO.write(image, "jpg", output)) {
            throw new IllegalStateException("No JPEG encoder is available for invoice page images.");
        }
        return Base64.getEncoder().encodeToString(output.toByteArray());
    }
}
