package org.booklore.tsundoku.email;

import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.booklore.model.dto.request.CreateEmailProviderRequest;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** hl-67n.103.12: the inline edit saved port -5 and a From address "bad". */
class EmailProviderRequestValidationTest {

    private final Validator validator = Validation.buildDefaultValidatorFactory().getValidator();

    private CreateEmailProviderRequest request(Integer port, String from) {
        CreateEmailProviderRequest r = new CreateEmailProviderRequest();
        r.setName("x");
        r.setHost("smtp.example.invalid");
        r.setPort(port);
        r.setFromAddress(from);
        return r;
    }

    @Test
    void refusesPortsOutsideTheTcpRange() {
        assertThat(validator.validate(request(-5, null))).isNotEmpty();
        assertThat(validator.validate(request(0, null))).isNotEmpty();
        assertThat(validator.validate(request(99999, null))).isNotEmpty();
        assertThat(validator.validate(request(587, null))).isEmpty();
    }

    @Test
    void refusesAFromAddressThatIsNotAnAddress() {
        assertThat(validator.validate(request(587, "bad"))).isNotEmpty();
        assertThat(validator.validate(request(587, "a@example.invalid"))).isEmpty();
    }

    @Test
    void anUpdateMayLeaveFieldsOut() {
        assertThat(validator.validate(request(null, null))).isEmpty();
    }
}
