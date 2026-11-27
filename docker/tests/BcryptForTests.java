import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.springframework.security.crypto.bcrypt.BCrypt;

/**
 * Bcrypt pour les tests des scripts de docker/secrets, sans htpasswd ni Docker.
 * Le secret est lu sur l'entrée standard, jamais en argument.
 *
 *   java -cp spring-security-crypto.jar BcryptForTests.java hash <coût>     écrit le hachage
 *   java -cp spring-security-crypto.jar BcryptForTests.java check <fichier> code 0 si l'une des
 *                                                                         lignes du fichier correspond
 */
public class BcryptForTests {

    public static void main(String[] args) throws Exception {
        String secret = new String(System.in.readAllBytes(), StandardCharsets.UTF_8);
        if (args[0].equals("hash")) {
            System.out.print(BCrypt.hashpw(secret, BCrypt.gensalt(Integer.parseInt(args[1]))));
            return;
        }
        for (String hash : Files.readAllLines(Path.of(args[1]))) {
            if (!hash.isBlank() && BCrypt.checkpw(secret, hash.trim())) {
                return;
            }
        }
        System.exit(1);
    }
}
