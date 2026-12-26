package com.accommodationfinder.service;

import com.accommodationfinder.model.User;
import com.accommodationfinder.security.RateLimiter;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.web.MockMultipartFile;

import javax.imageio.ImageIO;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class ImageStorageServiceTest {

    @TempDir Path folder;

    @Test
    void deletesOnlyOldPhotosThatNothingLinksTo() throws Exception {
        Path linked = file(UUID.randomUUID() + ".jpg", 30);
        Path linkedByFullUrl = file(UUID.randomUUID() + ".jpg", 30);
        Path abandoned = file(UUID.randomUUID() + ".jpg", 30);
        Path abandonedSmall = file(abandoned.getFileName().toString().replace(".jpg", "-small.jpg"), 30);
        Path justUploaded = file(UUID.randomUUID() + ".jpg", 0);
        Path notOurs = file("holiday.jpg", 30);

        int deleted = new ImageStorageService(folder.toString(), null).deleteUnused(
                List.of("/api/images/" + linked.getFileName(),
                        "https://api.example.com/api/images/" + linkedByFullUrl.getFileName(),
                        "https://picsum.photos/seed/1/900/600"),
                Duration.ofDays(7));

        assertThat(deleted).isEqualTo(1);
        assertThat(abandoned).doesNotExist();
        assertThat(abandonedSmall).doesNotExist();
        assertThat(linked).exists();
        assertThat(linkedByFullUrl).exists();
        assertThat(justUploaded).exists();
        assertThat(notOurs).exists();
    }

    @Test
    void storesASmallCopyForSearchResults() throws Exception {
        var photo = new java.awt.image.BufferedImage(2000, 1000, java.awt.image.BufferedImage.TYPE_INT_RGB);
        var bytes = new java.io.ByteArrayOutputStream();
        ImageIO.write(photo, "png", bytes);
        User landlord = new User();
        landlord.setId(1L);
        landlord.setEmailVerified(true);
        var storage = new ImageStorageService(folder.toString(), new RateLimiter(true));

        String url = storage.store(new MockMultipartFile("file", "a.png", "image/png", bytes.toByteArray()), landlord);

        String name = url.substring(url.lastIndexOf('/') + 1);
        assertThat(ImageIO.read(storage.find(name).toFile()).getWidth()).isEqualTo(1600);
        assertThat(ImageIO.read(storage.findSmall(name).toFile()).getWidth()).isEqualTo(800);
    }

    @Test
    void fallsBackToTheFullPhotoWhenThereIsNoSmallCopy() throws Exception {
        Path old = file(UUID.randomUUID() + ".jpg", 1);
        assertThat(new ImageStorageService(folder.toString(), null).findSmall(old.getFileName().toString())).isEqualTo(old);
    }

    private Path file(String name, int daysOld) throws Exception {
        Path file = Files.writeString(folder.resolve(name), "x");
        Files.setLastModifiedTime(file, FileTime.from(Instant.now().minus(Duration.ofDays(daysOld))));
        return file;
    }
}
