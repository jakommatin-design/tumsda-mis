package org.tumsda.tdcmis.members;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class MemberBaptismStatusTest {
    @Test
    void baptizedStatusDoesNotRequireADate() {
        assertEquals(MemberService.BaptismStatus.BAPTIZED, MemberService.normalizeBaptism(
                MemberService.BaptismStatus.BAPTIZED, null));
    }

    @Test
    void unbaptizedStatusCannotHaveADate() {
        ResponseStatusException exception = assertThrows(ResponseStatusException.class,
                () -> MemberService.normalizeBaptism(MemberService.BaptismStatus.NOT_BAPTIZED, LocalDate.now()));

        assertEquals(HttpStatus.BAD_REQUEST, exception.getStatusCode());
    }
}