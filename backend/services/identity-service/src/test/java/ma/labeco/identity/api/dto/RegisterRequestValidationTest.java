package ma.labeco.identity.api.dto;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import java.util.Set;
import java.util.stream.Collectors;
import ma.labeco.identity.api.dto.AuthDtos.RegisterRequest;
import org.junit.jupiter.api.Test;

/** Le serveur revalide ce que le formulaire du front verifie deja : on ne fait pas confiance au navigateur. */
class RegisterRequestValidationTest {

    private final Validator validator = Validation.buildDefaultValidatorFactory().getValidator();

    static RegisterRequest valid() {
        return new RegisterRequest("Laboratoire Atlas Bio", "002345678000091", "Laboratoire d'analyses médicales",
                "8, avenue Hassan II", "Rabat", "10000", "Karim", "Alaoui", "Responsable achats",
                "karim.alaoui@atlasbio.ma", "+212 6 12 34 56 78", "motdepasse-solide", true, false);
    }

    private Set<String> messages(RegisterRequest request) {
        return validator.validate(request).stream()
                .map(ConstraintViolation::getMessage)
                .collect(Collectors.toSet());
    }

    @Test
    void accepteUneInscriptionComplete() {
        assertThat(validator.validate(valid())).isEmpty();
    }

    @Test
    void exigeUnIceDeQuinzeChiffres() {
        RegisterRequest r = valid();
        RegisterRequest shortIce = new RegisterRequest(r.company(), "12345", r.laboratoryType(), r.address(),
                r.city(), r.postalCode(), r.firstName(), r.lastName(), r.role(), r.email(), r.phone(),
                r.password(), true, false);

        assertThat(messages(shortIce)).containsExactly("L'ICE doit comporter exactement 15 chiffres.");
    }

    @Test
    void refuseUnMotDePasseCourtEtDesConditionsNonAcceptees() {
        RegisterRequest r = valid();
        RegisterRequest weak = new RegisterRequest(r.company(), r.ice(), r.laboratoryType(), r.address(),
                r.city(), r.postalCode(), r.firstName(), r.lastName(), r.role(), r.email(), r.phone(),
                "court", false, false);

        assertThat(messages(weak)).containsExactlyInAnyOrder(
                "Le mot de passe doit faire au moins 8 caractères.",
                "Les conditions générales doivent être acceptées.");
    }
}
