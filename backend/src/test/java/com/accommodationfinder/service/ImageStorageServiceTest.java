package com.accommodationfinder.service;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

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
        Path justUploaded = file(UUID.randomUUID() + ".jpg", 0);
        Path notOurs = file("holiday.jpg", 30);

        int deleted = new ImageStorageService(folder.toString(), null).deleteUnused(
                List.of("/api/images/" + linked.getFileName(),
                        "https://api.example.com/api/images/" + linkedByFullUrl.getFileName(),
                        "https://picsum.photos/seed/1/900/600"),
                Duration.ofDays(7));

        assertThat(deleted).isEqualTo(1);
        assertThat(abandoned).doesNotExist();
        assertThat(linked).exists();
        assertThat(linkedByFullUrl).exists();
        assertThat(justUploaded).exists();
        assertThat(notOurs).exists();
    }

    private Path file(String name, int daysOld) throws Exception {
        Path file = Files.writeString(folder.resolve(name), "x");
        Files.setLastModifiedTime(file, FileTime.from(Instant.now().minus(Duration.ofDays(daysOld))));
        return file;
    }
}
