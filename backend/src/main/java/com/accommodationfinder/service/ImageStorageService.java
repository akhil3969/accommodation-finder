package com.accommodationfinder.service;

import com.accommodationfinder.exception.BadRequestException;
import com.accommodationfinder.exception.ResourceNotFoundException;
import com.accommodationfinder.exception.TooManyRequestsException;
import com.accommodationfinder.model.User;
import com.accommodationfinder.security.RateLimiter;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.Collection;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
public class ImageStorageService {
    private static final String GENERATED_NAME =
            "[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}\\.jpg";

    private static final int FULL_EDGE = 1600;
    /** Search results show a photo about 400 pixels wide, so this stays sharp on phone screens. */
    private static final int SMALL_EDGE = 800;

    private final Path root;
    private final RateLimiter limiter;

    public ImageStorageService(@Value("${app.images.directory:./uploads}") String directory, RateLimiter limiter) {
        root = Path.of(directory).toAbsolutePath().normalize();
        this.limiter = limiter;
    }

    public String store(MultipartFile file, User owner) throws IOException {
        AuthService.requireVerifiedEmail(owner, "upload listing photos");
        var limit = limiter.tryAcquire("images|" + owner.getId(), 20, Duration.ofHours(1));
        if (!limit.allowed()) throw new TooManyRequestsException("Photo upload limit reached; try again later", limit.retryAfterSeconds());
        if (file.isEmpty() || file.getSize() > 5L * 1024 * 1024) {
            throw new BadRequestException("Choose a non-empty JPEG or PNG up to 5 MB");
        }
        if (!Set.of("image/jpeg", "image/png").contains(String.valueOf(file.getContentType()))) {
            throw new BadRequestException("Only JPEG and PNG photos are supported");
        }
        BufferedImage source;
        try (var input = file.getInputStream(); ImageInputStream stream = ImageIO.createImageInputStream(input)) {
            if (stream == null) throw new BadRequestException("The photo could not be read");
            var readers = ImageIO.getImageReaders(stream);
            if (!readers.hasNext()) throw new BadRequestException("The file is not a valid photo");
            ImageReader reader = readers.next();
            try {
                if (!Set.of("jpeg", "png").contains(reader.getFormatName().toLowerCase(Locale.ROOT))) {
                    throw new BadRequestException("Only JPEG and PNG photos are supported");
                }
                reader.setInput(stream, true, true);
                int width = reader.getWidth(0);
                int height = reader.getHeight(0);
                if (width < 1 || height < 1 || (long) width * height > 16_000_000) {
                    throw new BadRequestException("Photos must contain at most 16 million pixels");
                }
                source = reader.read(0);
            } finally {
                reader.dispose();
            }
        } catch (javax.imageio.IIOException ex) {
            throw new BadRequestException("The photo is damaged or unsupported");
        }
        BufferedImage full = shrink(source, FULL_EDGE);
        Files.createDirectories(root);
        String name = UUID.randomUUID() + ".jpg";
        write(shrink(full, SMALL_EDGE), smallName(name));
        write(full, name);
        return "/api/images/" + name;
    }

    /** Always draws a new image, so EXIF and other metadata in the upload is left behind. */
    private static BufferedImage shrink(BufferedImage source, double longestEdge) {
        double scale = Math.min(1.0, longestEdge / Math.max(source.getWidth(), source.getHeight()));
        BufferedImage clean = new BufferedImage(Math.max(1, (int) (source.getWidth() * scale)),
                Math.max(1, (int) (source.getHeight() * scale)), BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = clean.createGraphics();
        try {
            graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            graphics.setColor(Color.WHITE);
            graphics.fillRect(0, 0, clean.getWidth(), clean.getHeight());
            graphics.drawImage(source, 0, 0, clean.getWidth(), clean.getHeight(), null);
        } finally {
            graphics.dispose();
        }
        return clean;
    }

    private void write(BufferedImage image, String name) throws IOException {
        Path temporary = Files.createTempFile(root, "photo-", ".tmp");
        try {
            if (!ImageIO.write(image, "jpeg", temporary.toFile())) throw new IOException("JPEG encoder unavailable");
            Files.move(temporary, root.resolve(name));
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    private static String smallName(String name) {
        return name.replace(".jpg", "-small.jpg");
    }

    /**
     * Deletes stored photos that no listing or profile links to any more. The grace period
     * protects a photo somebody uploaded but has not saved with their listing yet.
     */
    public int deleteUnused(Collection<String> linkedUrls, Duration grace) throws IOException {
        if (!Files.isDirectory(root)) return 0;
        Set<String> linked = linkedUrls.stream()
                .map(url -> url.substring(url.lastIndexOf('/') + 1))
                .collect(Collectors.toSet());
        Instant cutoff = Instant.now().minus(grace);
        int deleted = 0;
        try (var files = Files.newDirectoryStream(root, "*.jpg")) {
            for (Path file : files) {
                String name = file.getFileName().toString();
                if (name.matches(GENERATED_NAME) && !linked.contains(name)
                        && Files.getLastModifiedTime(file).toInstant().isBefore(cutoff)) {
                    Files.deleteIfExists(root.resolve(smallName(name)));
                    Files.deleteIfExists(file);
                    deleted++;
                }
            }
        }
        return deleted;
    }

    /** The small version, or the full photo when it was uploaded before small versions existed. */
    public Path findSmall(String name) {
        Path full = find(name);
        Path small = root.resolve(smallName(name));
        return Files.isRegularFile(small) ? small : full;
    }

    public Path find(String name) {
        if (!name.matches(GENERATED_NAME)) {
            throw new ResourceNotFoundException("Photo", name);
        }
        Path file = root.resolve(name);
        if (!Files.isRegularFile(file)) throw new ResourceNotFoundException("Photo", name);
        return file;
    }
}
