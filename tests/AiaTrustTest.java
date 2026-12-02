package de.ronny.pololauncher;

import java.io.ByteArrayInputStream;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;

public final class AiaTrustTest {
    private static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }

    public static void main(String[] args) throws Exception {
        byte[] pem = Files.readAllBytes(Paths.get("tests/fixtures/aia_leaf.pem"));
        X509Certificate leaf = AiaTrust.parse(pem);
        check("http://127.0.0.1:18080/int.der".equals(AiaTrust.issuerUrl(leaf)), "CA-Issuers link read from the AIA extension");
        X509Certificate other = (X509Certificate) CertificateFactory.getInstance("X.509")
                .generateCertificate(new ByteArrayInputStream(pem));
        check(other.getSubjectX500Principal().getName().contains("localhost"), "PEM certificate parses");
        System.out.println("AiaTrustTest: OK");
    }
}
