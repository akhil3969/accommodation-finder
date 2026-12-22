package com.accommodationfinder.controller;

import com.accommodationfinder.model.*;
import com.accommodationfinder.repository.*;
import com.accommodationfinder.security.JwtService;
import com.accommodationfinder.support.TestFixtures;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = "app.images.directory=target/test-uploads")
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ImageUploadIT {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired UserRepository users;
    @Autowired RoomRepository rooms;
    @Autowired PasswordEncoder encoder;
    @Autowired JwtService jwt;
    TestFixtures fixtures;
    User landlord;

    @BeforeEach
    void fixture() {
        fixtures = new TestFixtures(users, rooms, encoder, jwt);
        landlord = fixtures.user(Role.LANDLORD, true);
    }

    private MockMultipartFile png() throws Exception {
        var output = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(2000, 20, BufferedImage.TYPE_INT_RGB), "png", output);
        return new MockMultipartFile("file", "../../original.png", "image/png", output.toByteArray());
    }

    @Test
    void uploadsRealPhotoResizesAndServesPublicJpegUnderGeneratedName() throws Exception {
        String body = mvc.perform(multipart("/api/images").file(png())
            .header("Authorization", fixtures.bearer(landlord)))
            .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        String url = json.readTree(body).get("url").asText();
        assertThat(url).matches("/api/images/[0-9a-f-]{36}\\.jpg");
        try {
            byte[] bytes = mvc.perform(get(url)).andExpect(status().isOk())
                .andExpect(content().contentType("image/jpeg")).andReturn().getResponse().getContentAsByteArray();
            assertThat(ImageIO.read(new ByteArrayInputStream(bytes)).getWidth()).isEqualTo(1600);
        } finally {
            Files.deleteIfExists(Path.of("target/test-uploads", url.substring(url.lastIndexOf('/') + 1)));
        }
    }

    @Test
    void deniesAnonymousTenantAndUnverifiedLandlordUploads() throws Exception {
        mvc.perform(multipart("/api/images").file(png())).andExpect(status().isUnauthorized());
        mvc.perform(multipart("/api/images").file(png())
            .header("Authorization", fixtures.bearer(fixtures.user(Role.TENANT, true))))
            .andExpect(status().isForbidden());
        mvc.perform(multipart("/api/images").file(png())
            .header("Authorization", fixtures.bearer(fixtures.user(Role.LANDLORD, false))))
            .andExpect(status().isForbidden());
    }

    @Test
    void rejectsDisguisedExecutableUnsupportedTypeEmptyAndOversizedFiles() throws Exception {
        for (var file : new MockMultipartFile[]{
            new MockMultipartFile("file", "evil.png", "image/png", "<script>alert(1)</script>".getBytes()),
            new MockMultipartFile("file", "vector.svg", "image/svg+xml", "<svg/>".getBytes()),
            new MockMultipartFile("file", "empty.png", "image/png", new byte[0]),
            new MockMultipartFile("file", "large.png", "image/png", new byte[5 * 1024 * 1024 + 1])
        }) {
            mvc.perform(multipart("/api/images").file(file).header("Authorization", fixtures.bearer(landlord)))
                .andExpect(status().isBadRequest());
        }
    }

    @Test
    void missingFileAndInvalidNamesHaveUsefulErrors() throws Exception {
        mvc.perform(multipart("/api/images").header("Authorization", fixtures.bearer(landlord)))
            .andExpect(status().isBadRequest());
        mvc.perform(get("/api/images/application.yml")).andExpect(status().isNotFound());
        mvc.perform(get("/api/images/00000000-0000-0000-0000-000000000000.jpg"))
            .andExpect(status().isNotFound());
    }
}
