package org.tumsda.tdcmis.members;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.web.server.ResponseStatusException;

import java.util.LinkedHashMap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.http.HttpStatus.BAD_REQUEST;
import static org.springframework.http.HttpStatus.SERVICE_UNAVAILABLE;

class CloudinaryPhotoServiceTest {
    private static final String CHURCH_ID = "7d4d70ce-84dc-43a8-9d08-60435f0d4321";
    private static final String MEMBER_ID = "50f9cb5b-a1ec-465b-a97f-b18b890aab12";

    @Test
    void uploadFailsClearlyWhenCloudinaryIsNotConfigured() {
        CloudinaryPhotoService service = new CloudinaryPhotoService("", "", "", new ObjectMapper());

        ResponseStatusException exception = assertThrows(ResponseStatusException.class,
                () -> service.upload(CHURCH_ID, MEMBER_ID, null));

        assertEquals(SERVICE_UNAVAILABLE, exception.getStatusCode());
    }

    @Test
    void rejectsUnsupportedContentTypeBeforeMakingACloudinaryRequest() {
        CloudinaryPhotoService service = new CloudinaryPhotoService("tumsda-demo", "api-key", "api-secret", new ObjectMapper());
        MockMultipartFile file = new MockMultipartFile("file", "member.gif", "image/gif", new byte[]{1, 2, 3});

        ResponseStatusException exception = assertThrows(ResponseStatusException.class,
                () -> service.upload(CHURCH_ID, MEMBER_ID, file));

        assertEquals(BAD_REQUEST, exception.getStatusCode());
    }

    @Test
    void apiSignatureUsesCloudinaryCanonicalParameterOrdering() {
        LinkedHashMap<String, String> parameters = new LinkedHashMap<>();
        parameters.put("timestamp", "123");
        parameters.put("public_id", "tumsda/members/church/member");
        parameters.put("folder", "tumsda/members/church");

        assertEquals("da4232176820cbc5b0bec40dbcba2298e7fffbbb",
                CloudinaryPhotoService.apiSignature(parameters, "secret"));
    }

    @Test
    void authenticatedMemberPhotoUrlHasACloudinarySignature() {
        CloudinaryPhotoService service = new CloudinaryPhotoService("tumsda-demo", "api-key", "api-secret", new ObjectMapper());

        String url = service.deliveryUrl("tumsda/members/" + CHURCH_ID + "/" + MEMBER_ID + "-4ff4823d-2a55-47d1-92d3-fdc00c201c37", 123, "jpg");

        assertTrue(url.startsWith("https://res.cloudinary.com/tumsda-demo/image/authenticated/s--"));
        assertTrue(url.contains("/v123/tumsda/members/"));
    }
}