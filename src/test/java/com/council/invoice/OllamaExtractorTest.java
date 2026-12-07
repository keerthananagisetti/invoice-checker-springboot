package com.council.invoice;

import com.council.invoice.model.Invoice;
import com.council.invoice.service.OllamaExtractor;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class OllamaExtractorTest {
    @Test
    void sendsImageToLocalModelAndMapsStructuredResponse() throws Exception {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo("http://localhost:11434/api/chat"))
                .andExpect(method(HttpMethod.POST))
                .andRespond(withSuccess("""
                        {"message":{"content":"{\\"document_type\\":\\"invoice\\",\\"vendor_name\\":\\"Local Supplies\\",\\"invoice_number\\":\\"A-1\\",\\"invoice_date\\":\\"2026-12-01\\",\\"line_items\\":[],\\"field_confidence\\":{},\\"reader_notes\\":[]}"}}
                        """, MediaType.APPLICATION_JSON));

        ByteArrayOutputStream image = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(1, 1, BufferedImage.TYPE_INT_RGB), "jpg", image);
        OllamaExtractor extractor = new OllamaExtractor(builder, new ObjectMapper(),
                "http://localhost:11434", "gemma3:4b");

        Invoice result = extractor.extract(image.toByteArray(), "image/jpeg", "test.jpg");

        assertThat(extractor.isDemo()).isFalse();
        assertThat(extractor.name()).isEqualTo("ollama:gemma3:4b");
        assertThat(result.vendorName()).isEqualTo("Local Supplies");
        assertThat(result.invoiceNumber()).isEqualTo("A-1");
        server.verify();
    }
}
