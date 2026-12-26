package com.accommodationfinder.seo;

import com.accommodationfinder.model.Role;
import com.accommodationfinder.model.Room;
import com.accommodationfinder.repository.RoomRepository;
import com.accommodationfinder.repository.UserRepository;
import com.accommodationfinder.security.JwtService;
import com.accommodationfinder.support.TestFixtures;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import javax.xml.parsers.DocumentBuilderFactory;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = "app.frontend-url=https://example.test/")
@AutoConfigureMockMvc
@ActiveProfiles("test")
class SeoIT {

    @Autowired private MockMvc mvc;
    @Autowired private UserRepository users;
    @Autowired private RoomRepository rooms;
    @Autowired private PasswordEncoder encoder;
    @Autowired private JwtService jwt;
    @Autowired private ObjectMapper json;

    private Room room;

    @BeforeEach
    void listing() {
        TestFixtures fixtures = new TestFixtures(users, rooms, encoder, jwt);
        room = fixtures.room(fixtures.user(Role.LANDLORD, true));
    }

    @Test
    void robotsPointsToASitemapThatIsValidXmlAndLeavesHiddenListingsOut() throws Exception {
        assertThat(fetch("/robots.txt", null)).contains("Sitemap: https://example.test/sitemap.xml");

        String sitemap = fetch("/sitemap.xml", null);
        DocumentBuilderFactory.newInstance().newDocumentBuilder()
                .parse(new ByteArrayInputStream(sitemap.getBytes(StandardCharsets.UTF_8)));
        assertThat(sitemap).contains("<loc>https://example.test/rooms/" + room.getId() + "</loc>");

        room.setHidden(true);
        rooms.save(room);
        assertThat(fetch("/sitemap.xml", null)).doesNotContain("/rooms/" + room.getId() + "<");
    }

    @Test
    void aListingHasItsOwnTitlePreviewAndStructuredData() throws Exception {
        room.getImages().add("/api/images/photo.jpg");
        rooms.save(room);
        String head = fetch("/seo/head", "/rooms/" + room.getId());

        assertThat(head).contains("<title>Studio near the canal, Paris - AccomFinder</title>",
                "content=\"index, follow\"", "og:image\" content=\"https://example.test/api/images/photo.jpg\"",
                "rel=\"canonical\" href=\"https://example.test/rooms/" + room.getId() + "\"");
        JsonNode data = json.readTree(head.substring(head.indexOf("ld+json\">") + 9, head.indexOf("</script>")));
        assertThat(data.at("/@type").asText()).isEqualTo("RealEstateListing");
        assertThat(data.at("/offers/priceSpecification/price").asInt()).isEqualTo(850);
        assertThat(fetch("/seo/body", "/rooms/" + room.getId())).contains("<h1>Studio near the canal</h1>");
    }

    @Test
    void aListingCannotInjectMarkup() throws Exception {
        room.setTitle("</title></script><script>alert(1)</script>");
        room.setDescription("<img src=x onerror=alert(1)> \" onload=\"x");
        rooms.save(room);
        for (String part : new String[]{"/seo/head", "/seo/body"}) {
            assertThat(fetch(part, "/rooms/" + room.getId())).doesNotContain("<script>alert", "<img", "\" onload=\"x");
        }
    }

    @Test
    void missingHiddenAndPrivatePagesAreNotIndexed() throws Exception {
        assertThat(fetch("/seo/head", "/rooms/999999")).contains("content=\"noindex\"");
        assertThat(fetch("/seo/head", "/messages")).contains("content=\"noindex\"");
        room.setHidden(true);
        rooms.save(room);
        assertThat(fetch("/seo/head", "/rooms/" + room.getId())).contains("noindex").doesNotContain("canal");
    }

    private String fetch(String url, String page) throws Exception {
        var request = get(url);
        if (page != null) request.header("X-Page-Path", page);
        return mvc.perform(request).andExpect(status().isOk()).andReturn().getResponse()
                .getContentAsString(StandardCharsets.UTF_8);
    }
}
