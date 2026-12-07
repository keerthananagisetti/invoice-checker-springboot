package com.council.invoice;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.MediaType;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.council.invoice.repo.ApprovedInvoiceRepository;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** End-to-end through the REST API in demo mode, with an in-memory database. */
@SpringBootTest(properties = {"anthropic.api-key=", "spring.datasource.url=jdbc:h2:mem:apitest"})
@AutoConfigureMockMvc
@DirtiesContext
class InvoiceApiTest {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper mapper;
    @Autowired ApprovedInvoiceRepository approvedInvoices;

    @BeforeEach
    void clearApprovedInvoices() {
        approvedInvoices.deleteAll();
    }

    byte[] pdf(String name) throws Exception {
        return new ClassPathResource("static/samples/" + name).getContentAsByteArray();
    }

    JsonNode extract(String name) throws Exception {
        String body = mvc.perform(post("/api/extract").contentType(MediaType.APPLICATION_PDF)
                        .header("X-Filename", name).content(pdf(name)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return mapper.readTree(body);
    }

    @Test
    void approveThenDuplicateIsBlocked() throws Exception {
        JsonNode first = extract("01_clean_stationery.pdf");
        org.assertj.core.api.Assertions.assertThat(first.at("/checks/status").asText()).isEqualTo("READY");
        org.assertj.core.api.Assertions.assertThat(first.at("/invoice/invoice_number").asText()).isEqualTo("INV-10421");

        String approve = "{\"invoice\":" + first.get("invoice") + ",\"clerk\":\"J Smith\"}";
        mvc.perform(post("/api/approve").contentType(MediaType.APPLICATION_JSON).content(approve))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.clerk").value("J Smith"))
                .andExpect(jsonPath("$.vendor_name").value("Office Supplies Ltd"));

        JsonNode dup = extract("04_duplicate_of_01.pdf");
        org.assertj.core.api.Assertions.assertThat(dup.at("/checks/status").asText()).isEqualTo("BLOCKED");

        // The server refuses to approve it even if the UI is bypassed.
        String approveDup = "{\"invoice\":" + dup.get("invoice") + ",\"clerk\":\"J Smith\",\"note\":\"looks fine\"}";
        mvc.perform(post("/api/approve").contentType(MediaType.APPLICATION_JSON).content(approveDup))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value(org.hamcrest.Matchers.startsWith("DUPLICATE:")));

        mvc.perform(get("/api/approved")).andExpect(jsonPath("$.length()").value(1));
    }

    @Test
    void overlappingApprovalsCannotStoreTheSameNormalizedIdentityTwice() throws Exception {
        JsonNode first = extract("01_clean_stationery.pdf");
        String approve = "{\"invoice\":" + first.get("invoice") + ",\"clerk\":\"J Smith\"}";
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            var firstApproval = executor.submit(() -> {
                if (!start.await(10, TimeUnit.SECONDS)) throw new IllegalStateException("Start timed out.");
                return mvc.perform(post("/api/approve").contentType(MediaType.APPLICATION_JSON).content(approve))
                        .andReturn();
            });
            var secondApproval = executor.submit(() -> {
                if (!start.await(10, TimeUnit.SECONDS)) throw new IllegalStateException("Start timed out.");
                return mvc.perform(post("/api/approve").contentType(MediaType.APPLICATION_JSON).content(approve))
                        .andReturn();
            });
            start.countDown();

            MvcResult firstResult = firstApproval.get(15, TimeUnit.SECONDS);
            MvcResult secondResult = secondApproval.get(15, TimeUnit.SECONDS);
            org.assertj.core.api.Assertions.assertThat(new int[]{
                    firstResult.getResponse().getStatus(), secondResult.getResponse().getStatus()})
                    .containsExactlyInAnyOrder(200, 409);

            MvcResult conflict = firstResult.getResponse().getStatus() == 409 ? firstResult : secondResult;
            JsonNode error = mapper.readTree(conflict.getResponse().getContentAsString());
            org.assertj.core.api.Assertions.assertThat(error.path("error").asText()).startsWith("DUPLICATE:");
            mvc.perform(get("/api/approved")).andExpect(jsonPath("$.length()").value(1));
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void reviewItemsNeedANote() throws Exception {
        JsonNode scan = extract("02_scanned_grounds_maintenance.pdf");
        String noNote = "{\"invoice\":" + scan.get("invoice") + ",\"clerk\":\"J Smith\"}";
        mvc.perform(post("/api/approve").contentType(MediaType.APPLICATION_JSON).content(noNote))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").exists());
    }

    @Test
    void demoModeRefusesUnknownFilesAndBadTypes() throws Exception {
        mvc.perform(post("/api/extract").contentType(MediaType.APPLICATION_PDF).header("X-Filename", "random.pdf")
                        .content(pdf("01_clean_stationery.pdf")))
                .andExpect(status().isUnprocessableEntity());
        mvc.perform(post("/api/extract").contentType(MediaType.TEXT_PLAIN).content("hello"))
                .andExpect(status().isUnsupportedMediaType());
    }

    @Test
    void acceptsPhotoUploads() throws Exception {
        mvc.perform(post("/api/extract").contentType(MediaType.IMAGE_JPEG).header("X-Filename", "08_phone_photo.jpg")
                        .content(pdf("08_phone_photo.jpg")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.invoice.invoice_number").value("HH-5521"))
                .andExpect(jsonPath("$.checks.status").value("NEEDS_REVIEW"));
    }

    @Test
    void servesThePage() throws Exception {
        mvc.perform(get("/")).andExpect(status().isOk());
        mvc.perform(get("/api/info")).andExpect(jsonPath("$.demo").value(true));
    }

    @Test
    void missingFaviconReturnsNotFound() throws Exception {
        mvc.perform(get("/favicon.ico")).andExpect(status().isNotFound());
    }
}
