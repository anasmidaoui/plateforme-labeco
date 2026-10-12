package ma.labeco.identity.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.HashSet;
import java.util.Set;
import org.junit.jupiter.api.Test;

class ResetTokensTest {

    @Test
    void unJetonSeColleTelQuelDansUnLienEtNeSeRepetePas() {
        Set<String> seen = new HashSet<>();
        for (int i = 0; i < 1000; i++) {
            String token = ResetTokens.newToken();
            assertThat(token).hasSize(43).matches("[A-Za-z0-9_-]+");
            assertThat(seen.add(token)).isTrue();
        }
    }

    @Test
    void leHacheEstStableEtNeRevelePasLeJeton() {
        String token = ResetTokens.newToken();

        assertThat(ResetTokens.hash(token)).isEqualTo(ResetTokens.hash(token)).hasSize(64).doesNotContain(token);
        assertThat(ResetTokens.hash("abc"))
                .isEqualTo("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad");
    }
}
