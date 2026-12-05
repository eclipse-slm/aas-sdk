package org.eclipse.slm.aas.server.core.error;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AasServerExceptionTest {

    @Test
    void everyDomainErrorHasItsStatus() {
        assertThat(new BadRequestException("m").status()).isEqualTo(400);
        assertThat(new UnauthorizedException("m").status()).isEqualTo(401);
        assertThat(new ForbiddenException("m").status()).isEqualTo(403);
        assertThat(new NotFoundException("m").status()).isEqualTo(404);
        assertThat(new MethodNotAllowedException("PUT", List.of("GET")).status()).isEqualTo(405);
        assertThat(new ConflictException("m").status()).isEqualTo(409);
        assertThat(new NotImplementedException("m").status()).isEqualTo(501);
        assertThat(new BadGatewayException("m").status()).isEqualTo(502);
    }

    /** A subclass with a status outside the supported set fails when it is created, not when it is answered. */
    private static final class Teapot extends AasServerException {
        Teapot() {
            super(418, "teapot");
        }
    }

    @Test
    void rejectsStatusesTheServerDoesNotAnswer() {
        assertThatThrownBy(Teapot::new).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("418");
    }
}
