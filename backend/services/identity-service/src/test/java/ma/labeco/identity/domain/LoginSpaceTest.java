package ma.labeco.identity.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ma.labeco.common.core.BusinessException;
import org.junit.jupiter.api.Test;

class LoginSpaceTest {

    @Test
    void sansPrecisionCEstLaBoutique() {
        assertThat(LoginSpace.of(null)).isEqualTo(LoginSpace.BOUTIQUE);
        assertThat(LoginSpace.of(" ")).isEqualTo(LoginSpace.BOUTIQUE);
        assertThat(LoginSpace.of("Console")).isEqualTo(LoginSpace.CONSOLE);
        assertThatThrownBy(() -> LoginSpace.of("ailleurs")).isInstanceOf(BusinessException.class);
    }

    @Test
    void chaqueSiteNOuvreLaSessionQuAuRoleQuiLuiRevient() {
        assertThatCode(() -> LoginSpace.BOUTIQUE.requireRole("client")).doesNotThrowAnyException();
        assertThatCode(() -> LoginSpace.CONSOLE.requireRole("admin")).doesNotThrowAnyException();
        assertThatThrownBy(() -> LoginSpace.BOUTIQUE.requireRole("admin"))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("console");
        assertThatThrownBy(() -> LoginSpace.CONSOLE.requireRole("client"))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("réservée au personnel");
    }
}
