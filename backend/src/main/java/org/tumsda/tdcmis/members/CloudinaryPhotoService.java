package org.tumsda.tdcmis.members;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;

@Service
public class CloudinaryPhotoService {
    private static final long MAX_FILE_SIZE = 5L * 1024 * 1024;
    private static final int MAX_DIMENSION = 4096;
    private static final long MAX_PIXELS = 12_000_000;

    private final String cloudName;
    private final String apiKey;
    private final String apiSecret;
    private final ObjectMapper objectMapper;
    private final HttpClient httpClient;

    public CloudinaryPhotoService(
            @Value("${tumsda.cloudinary.cloud-name:}") String cloudName,
            @Value("${tumsda.cloudinary.api-key:}") String apiKey,
            @Value("${tumsda.cloudinary.api-secret:}") String apiSecret,
            ObjectMapper objectMapper) {
        this.cloudName = cloudName;
        this.apiKey = apiKey;
        this.apiSecret = apiSecret;
        this.objectMapper = objectMapper;
        this.httpClient = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(8)).build();
    }

    public CloudinaryPhoto upload(String churchId, String memberId, MultipartFile file) {
        return uploadToFolder("members", churchId, memberId, file);
    }

    public CloudinaryPhoto uploadUserAvatar(String churchId, String userId, MultipartFile file) {
        return uploadToFolder("users", churchId, userId, file);
    }

    private CloudinaryPhoto uploadToFolder(String kind, String churchId, String ownerId, MultipartFile file) {
        requireConfigured();
        byte[] image = readAndValidate(file);
        String format = validateImage(image, file.getContentType());
        String publicId = "tumsda/" + kind + "/" + safeId(churchId) + "/" + safeId(ownerId) + "-" + UUID.randomUUID();
        long timestamp = Instant.now().getEpochSecond();
        Map<String, String> signedFields = new TreeMap<>();
        signedFields.put("public_id", publicId);
        signedFields.put("timestamp", Long.toString(timestamp));
        signedFields.put("type", "authenticated");
        String signature = apiSignature(signedFields, apiSecret);
        String boundary = "----TumsdaMis" + UUID.randomUUID().toString().replace("-", "");
        byte[] body = multipartBody(boundary, signedFields, image,
                format.equals("png") ? "image/png" : "image/jpeg", signature);
        URI endpoint = URI.create("https://api.cloudinary.com/v1_1/" + cloudName + "/image/upload");
        HttpRequest request = HttpRequest.newBuilder(endpoint)
                .timeout(Duration.ofSeconds(45))
                .header("Content-Type", "multipart/form-data; boundary=" + boundary)
                .POST(HttpRequest.BodyPublishers.ofByteArray(body))
                .build();
        try {
            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Cloudinary could not store the member photo");
            }
            JsonNode result = objectMapper.readTree(response.body());
            String savedPublicId = result.path("public_id").asText();
            long version = result.path("version").asLong(-1);
            String savedFormat = result.path("format").asText();
            if (savedPublicId == null || savedPublicId.isBlank() || version < 1 || savedFormat == null || savedFormat.isBlank()) {
                throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Cloudinary returned incomplete member photo metadata");
            }
            String normalizedFormat = "jpeg".equalsIgnoreCase(savedFormat) ? "jpg" : savedFormat.toLowerCase();
            return new CloudinaryPhoto(savedPublicId, version, normalizedFormat, deliveryUrl(savedPublicId, version, normalizedFormat));
        } catch (IOException exception) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Could not read the Cloudinary response");
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Cloudinary photo upload was interrupted");
        }
    }

    public String deliveryUrl(String publicId, long version, String format) {
        if (!isConfigured() || publicId == null || !publicId.matches("tumsda/(members|users)/[a-zA-Z0-9_/-]+")
                || version < 1 || format == null || !format.matches("jpg|png")) {
            return null;
        }
        String toSign = publicId + "." + format;
        String signature = Base64.getUrlEncoder().withoutPadding()
                .encodeToString(sha1((toSign + apiSecret).getBytes(StandardCharsets.UTF_8)))
                .substring(0, 8);
        return "https://res.cloudinary.com/" + cloudName + "/image/authenticated/s--" + signature + "--/v" + version + "/" + toSign;
    }

    public void delete(String publicId) {
        requireConfigured();
        if (publicId == null || !publicId.matches("tumsda/(members|users)/[a-zA-Z0-9_/-]+")) return;
        long timestamp = Instant.now().getEpochSecond();
        Map<String, String> signedFields = new TreeMap<>();
        signedFields.put("public_id", publicId);
        signedFields.put("timestamp", Long.toString(timestamp));
        signedFields.put("type", "authenticated");
        String signature = apiSignature(signedFields, apiSecret);
        String body = "public_id=" + encode(publicId) + "&timestamp=" + timestamp + "&type=authenticated&api_key=" + encode(apiKey)
                + "&signature=" + encode(signature);
        URI endpoint = URI.create("https://api.cloudinary.com/v1_1/" + cloudName + "/image/destroy");
        HttpRequest request = HttpRequest.newBuilder(endpoint)
                .timeout(Duration.ofSeconds(30))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
                .build();
        try {
            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Cloudinary could not remove the previous member photo");
            }
        } catch (IOException exception) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Could not reach Cloudinary to remove the previous member photo");
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Cloudinary photo removal was interrupted");
        }
    }

    static String apiSignature(Map<String, String> parameters, String secret) {
        String serialized = parameters.entrySet().stream()
                .sorted(Map.Entry.comparingByKey())
                .map(entry -> entry.getKey() + "=" + entry.getValue())
                .reduce((left, right) -> left + "&" + right)
                .orElse("");
        return HexFormat.of().formatHex(sha1((serialized + secret).getBytes(StandardCharsets.UTF_8)));
    }

    private String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }

    public boolean isConfigured() {
        return cloudName.matches("[a-zA-Z0-9-]{2,100}") && !apiKey.isBlank() && !apiSecret.isBlank();
    }

    private void requireConfigured() {
        if (!isConfigured()) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                    "Cloudinary is not configured on the MIS API; ask the system administrator to configure its server-side environment variables");
        }
    }

    private byte[] readAndValidate(MultipartFile file) {
        if (file == null || file.isEmpty() || file.getSize() > MAX_FILE_SIZE) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Choose a JPEG or PNG photo up to 5 MB");
        }
        try {
            byte[] image = file.getBytes();
            if (image.length == 0 || image.length > MAX_FILE_SIZE) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Choose a JPEG or PNG photo up to 5 MB");
            }
            return image;
        } catch (IOException exception) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Could not read the selected photo");
        }
    }

    private String validateImage(byte[] image, String contentType) {
        if (!"image/jpeg".equalsIgnoreCase(contentType) && !"image/png".equalsIgnoreCase(contentType)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Only JPEG and PNG member photos are supported");
        }
        try (ImageInputStream input = ImageIO.createImageInputStream(new ByteArrayInputStream(image))) {
            if (input == null) throw invalidImage();
            var readers = ImageIO.getImageReaders(input);
            if (!readers.hasNext()) throw invalidImage();
            ImageReader reader = readers.next();
            try {
                reader.setInput(input, true, true);
                int width = reader.getWidth(0);
                int height = reader.getHeight(0);
                if (width < 1 || height < 1 || width > MAX_DIMENSION || height > MAX_DIMENSION
                        || (long) width * height > MAX_PIXELS) {
                    throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Photo dimensions must not exceed 4096 × 4096 pixels");
                }
                String detectedFormat = reader.getFormatName().toLowerCase();
                String expected = "image/png".equalsIgnoreCase(contentType) ? "png" : "jpeg";
                if (!(expected.equals(detectedFormat) || (expected.equals("jpeg") && detectedFormat.equals("jpg")))) {
                    throw invalidImage();
                }
                return expected.equals("jpeg") ? "jpg" : "png";
            } finally {
                reader.dispose();
            }
        } catch (IOException exception) {
            throw invalidImage();
        }
    }

    private byte[] multipartBody(String boundary, Map<String, String> fields, byte[] image, String contentType, String signature) {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        fields.forEach((name, value) -> {
            write(output, "--" + boundary + "\r\nContent-Disposition: form-data; name=\"" + name + "\"\r\n\r\n"
                    + value + "\r\n");
        });
        write(output, "--" + boundary + "\r\nContent-Disposition: form-data; name=\"api_key\"\r\n\r\n" + apiKey + "\r\n");
        write(output, "--" + boundary + "\r\nContent-Disposition: form-data; name=\"signature\"\r\n\r\n" + signature + "\r\n");
        write(output, "--" + boundary + "\r\nContent-Disposition: form-data; name=\"file\"; filename=\"member-photo\"\r\n"
                + "Content-Type: " + contentType + "\r\n\r\n");
        output.writeBytes(image);
        write(output, "\r\n--" + boundary + "--\r\n");
        return output.toByteArray();
    }


    private void write(ByteArrayOutputStream output, String value) {
        output.writeBytes(value.getBytes(StandardCharsets.UTF_8));
    }

    private String safeId(String value) {
        if (value == null || !value.matches("[a-fA-F0-9-]{36}")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Member or church identifier is invalid");
        }
        return value;
    }

    private ResponseStatusException invalidImage() {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, "The selected file is not a valid JPEG or PNG image");
    }

    private static byte[] sha1(byte[] value) {
        try {
            return MessageDigest.getInstance("SHA-1").digest(value);
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-1 is unavailable", exception);
        }
    }


    public record CloudinaryPhoto(String publicId, long version, String format, String url) { }
}