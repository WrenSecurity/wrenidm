/*
 * The contents of this file are subject to the terms of the Common Development and
 * Distribution License (the License). You may not use this file except in compliance with the
 * License.
 *
 * You can obtain a copy of the License at legal/CDDLv1.0.txt. See the License for the
 * specific language governing permission and limitations under the License.
 *
 * When distributing Covered Software, include this CDDL Header Notice in each file and include
 * the License file at legal/CDDLv1.0.txt. If applicable, add the following below the CDDL
 * Header, with the fields enclosed by brackets [] replaced by your own identifying
 * information: "Portions copyright [year] [name of copyright owner]".
 *
 * Copyright 2014-2016 ForgeRock AS.
 * Portions Copyright 2018-2026 Wren Security.
 */

package org.forgerock.openidm.security.impl;

import static org.forgerock.json.JsonValue.field;
import static org.forgerock.json.JsonValue.json;
import static org.forgerock.json.JsonValue.object;
import static org.forgerock.json.resource.test.assertj.AssertJActionResponseAssert.assertThat;
import static org.forgerock.openidm.security.impl.SecurityTestUtils.createKeyStores;
import static org.mockito.Mockito.mock;

import java.security.KeyStore;
import java.security.PrivateKey;
import java.security.Security;
import java.security.cert.Certificate;
import java.util.HashMap;
import java.util.Map;
import org.assertj.core.api.Assertions;
import org.bouncycastle.asn1.x500.X500Name;
import org.bouncycastle.asn1.x500.style.BCStyle;
import org.bouncycastle.pkcs.PKCS10CertificationRequest;
import org.bouncycastle.jce.provider.BouncyCastleProvider;
import org.forgerock.json.JsonValue;
import org.forgerock.json.resource.ActionRequest;
import org.forgerock.json.resource.ActionResponse;
import org.forgerock.json.resource.BadRequestException;
import org.forgerock.json.resource.Requests;
import org.forgerock.json.resource.ResourceException;
import org.forgerock.json.resource.test.assertj.AssertJActionResponseAssert;
import org.forgerock.json.test.assertj.AssertJJsonValueAssert;
import org.forgerock.openidm.core.IdentityServerTestUtils;
import org.forgerock.openidm.crypto.impl.CryptoServiceImpl;
import org.forgerock.openidm.keystore.KeyStoreManagementService;
import org.forgerock.openidm.keystore.KeyStoreService;
import org.forgerock.openidm.keystore.impl.KeyStoreServiceImpl;
import org.forgerock.openidm.util.CertUtil;
import org.forgerock.openidm.util.DateUtil;
import org.forgerock.services.context.RootContext;
import org.forgerock.util.encode.Base64;
import org.forgerock.util.promise.Promise;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;

public class KeystoreResourceProviderTest {

    private static final String BEGIN_CERT = "-----BEGIN CERTIFICATE-----";
    private static final String END_CERT = "-----END CERTIFICATE-----";

    private static final String KEYSTORE_PASSWORD = "changeit";
    private static final String TEST_CERT_ALIAS = "testCert";

    @BeforeClass
    public void runInitalSetup() throws Exception {
        Security.addProvider(new BouncyCastleProvider());

        IdentityServerTestUtils.initInstanceForTest(this.getClass());
        IdentityServerTestUtils.verifyBootPropertiesLoaded();
    }

    @Test
    public void testActionGenerateCert() throws Exception {
        //given
        createKeyStores();
        final KeyStoreServiceImpl keyStoreService = new KeyStoreServiceImpl();
        keyStoreService.activate(null);
        final KeystoreResourceProvider keystoreResourceProvider = createKeyStoreResourceProvider(keyStoreService);
        ActionRequest actionRequest =
                Requests.newActionRequest("", KeystoreResourceProvider.ACTION_GENERATE_CERT);
        actionRequest.setContent(createGenerateCertActionContent(true));

        //when
        final Promise<ActionResponse, ResourceException> result =
                keystoreResourceProvider.actionInstance(new RootContext(), actionRequest);

        //then
        final JsonValue content = result.get().getJsonContent();
        AssertJActionResponseAssert.assertThat(result).succeeded();
        AssertJJsonValueAssert.assertThat(content).doesNotContain("privateKey");
        checkResultForRequiredFields(content);
        checkKeyStoreEntry(content, keyStoreService);
    }

    @Test
    public void testActionGenerateCSR() throws Exception {
        //given
        createKeyStores();
        final KeyStoreServiceImpl keyStoreService = new KeyStoreServiceImpl();
        keyStoreService.activate(null);
        final KeystoreResourceProvider keystoreResourceProvider = createKeyStoreResourceProvider(keyStoreService);
        ActionRequest actionRequest =
                Requests.newActionRequest("", KeystoreResourceProvider.ACTION_GENERATE_CSR);
        actionRequest.setContent(
                json(object(
                        field("alias", TEST_CERT_ALIAS),
                        field("CN", "openidm-csr")
                )));

        //when
        final Promise<ActionResponse, ResourceException> result =
                keystoreResourceProvider.actionInstance(new RootContext(), actionRequest);

        //then
        final JsonValue content = result.get().getJsonContent();
        AssertJActionResponseAssert.assertThat(result).succeeded();
        AssertJJsonValueAssert.assertThat(content).doesNotContain("privateKey");
        AssertJJsonValueAssert.assertThat(content).hasObject("publicKey");
        AssertJJsonValueAssert.assertThat(content).hasString("csr");
    }

    @Test
    public void testActionGenerateCSRWithCountry() throws Exception {
        createKeyStores();
        final KeyStoreServiceImpl keyStoreService = new KeyStoreServiceImpl();
        keyStoreService.activate(null);
        final KeystoreResourceProvider keystoreResourceProvider = createKeyStoreResourceProvider(keyStoreService);
        ActionRequest actionRequest = Requests.newActionRequest("", KeystoreResourceProvider.ACTION_GENERATE_CSR);
        actionRequest.setContent(
                json(object(
                        field("alias", TEST_CERT_ALIAS),
                        field("CN", "wrenidm-csr"),
                        field("C", "CZ")
                )));

        final Promise<ActionResponse, ResourceException> result =
                keystoreResourceProvider.actionInstance(new RootContext(), actionRequest);

        AssertJActionResponseAssert.assertThat(result).succeeded();
        final PKCS10CertificationRequest csr = CertUtil.fromPem(result.get().getJsonContent().get("csr").asString());
        final X500Name subject = csr.getSubject();
        Assertions.assertThat(subject.getRDNs(BCStyle.C)).hasSize(1);
        Assertions.assertThat(subject.getRDNs(BCStyle.C)[0].getFirst().getValue().toString()).isEqualTo("CZ");
    }

    @Test
    public void testActionGenerateCSRWithoutCountry() throws Exception {
        createKeyStores();
        final KeyStoreServiceImpl keyStoreService = new KeyStoreServiceImpl();
        keyStoreService.activate(null);
        final KeystoreResourceProvider keystoreResourceProvider = createKeyStoreResourceProvider(keyStoreService);
        ActionRequest actionRequest = Requests.newActionRequest("", KeystoreResourceProvider.ACTION_GENERATE_CSR);
        actionRequest.setContent(
                json(object(
                        field("alias", TEST_CERT_ALIAS),
                        field("CN", "wrenidm-csr")
                )));

        final Promise<ActionResponse, ResourceException> result =
                keystoreResourceProvider.actionInstance(new RootContext(), actionRequest);

        AssertJActionResponseAssert.assertThat(result).succeeded();
        final PKCS10CertificationRequest csr = CertUtil.fromPem(result.get().getJsonContent().get("csr").asString());
        Assertions.assertThat(csr.getSubject().getRDNs(BCStyle.C)).isEmpty();
    }

    @Test
    public void testActionGenerateCSRWithInvalidCountry() throws Exception {
        createKeyStores();
        final KeyStoreServiceImpl keyStoreService = new KeyStoreServiceImpl();
        keyStoreService.activate(null);
        final KeystoreResourceProvider keystoreResourceProvider = createKeyStoreResourceProvider(keyStoreService);
        ActionRequest actionRequest = Requests.newActionRequest("", KeystoreResourceProvider.ACTION_GENERATE_CSR);
        actionRequest.setContent(
                json(object(
                        field("alias", TEST_CERT_ALIAS),
                        field("CN", "wrenidm-csr"),
                        field("C", "None")
                )));

        final Promise<ActionResponse, ResourceException> result =
                keystoreResourceProvider.actionInstance(new RootContext(), actionRequest);

        assertThat(result).failedWithException().isInstanceOf(BadRequestException.class);
    }

    @Test
    public void testActionGenerateCertWithoutAlias() throws Exception {
        //given
        createKeyStores();
        final KeyStoreServiceImpl keyStoreService = new KeyStoreServiceImpl();
        keyStoreService.activate(null);
        final KeystoreResourceProvider keystoreResourceProvider = createKeyStoreResourceProvider(keyStoreService);
        ActionRequest actionRequest =
                Requests.newActionRequest("", KeystoreResourceProvider.ACTION_GENERATE_CERT);
        final JsonValue content = createGenerateCertActionContent(true);
        content.remove("alias");
        actionRequest.setContent(content);

        //when
        final Promise<ActionResponse, ResourceException> result =
                keystoreResourceProvider.actionInstance(new RootContext(), actionRequest);

        // then
        assertThat(result).failedWithException().isInstanceOf(ResourceException.class);
    }

    @Test
    public void testActionGenerateCertWithAliasAlreadyInUse() throws Exception {
        //given
        createKeyStores();
        final KeyStoreServiceImpl keyStoreService = new KeyStoreServiceImpl();
        keyStoreService.activate(null);
        final KeystoreResourceProvider keystoreResourceProvider = createKeyStoreResourceProvider(keyStoreService);
        ActionRequest actionRequest =
                Requests.newActionRequest("", KeystoreResourceProvider.ACTION_GENERATE_CERT);
        actionRequest.setContent(createGenerateCertActionContent(true));

        //when
        Promise<ActionResponse, ResourceException> result =
                keystoreResourceProvider.actionInstance(new RootContext(), actionRequest);
        assertThat(result).succeeded();

        result = keystoreResourceProvider.actionInstance(new RootContext(), actionRequest);
        assertThat(result).failedWithException().isInstanceOf(ResourceException.class);
    }

    private KeystoreResourceProvider createKeyStoreResourceProvider(final KeyStoreService keyStoreService)
            throws Exception {
        final KeyStoreManagementService keyStoreManagementService = mock(KeyStoreManagementService.class);
        final CryptoServiceImpl cryptoService = new CryptoServiceImpl();
        cryptoService.bindKeyStoreService(keyStoreService);
        cryptoService.activate(null);
        return new KeystoreResourceProvider("keystore", keyStoreService, new TestRepositoryService(), cryptoService,
                keyStoreManagementService);
    }

    private JsonValue createGenerateCertActionContent(final boolean returnPrivateKey) {
        final DateUtil dateUtil = DateUtil.getDateUtil();
        final Map<String,Object> content = new HashMap<>();
        content.put("alias", TEST_CERT_ALIAS);
        content.put("algorithm", KeystoreResourceProvider.DEFAULT_ALGORITHM);
        content.put("signatureAlgorithm", KeystoreResourceProvider.DEFAULT_SIGNATURE_ALGORITHM);
        content.put("keySize", KeystoreResourceProvider.DEFAULT_KEY_SIZE);
        content.put("domainName","domainName");
        content.put("validFrom", dateUtil.now());
        content.put("validTo", dateUtil.parseIfDate(dateUtil.currentDateTime().plusDays(1).toDate().toString()));
        content.put("returnPrivateKey", returnPrivateKey);
        return new JsonValue(content);
    }

    private void checkResultForRequiredFields(final JsonValue result) {
        AssertJJsonValueAssert.assertThat(result).isNotNull();
        AssertJJsonValueAssert.assertThat(result).hasString("_id");
        AssertJJsonValueAssert.assertThat(result).hasString("type");
        AssertJJsonValueAssert.assertThat(result).hasString("cert");
        AssertJJsonValueAssert.assertThat(result).hasObject("publicKey");
    }

    private void checkKeyStoreEntry(final JsonValue result, final KeyStoreService keyStoreService) throws Exception {
        final KeyStore.PrivateKeyEntry privateKeyEntry = (KeyStore.PrivateKeyEntry) keyStoreService
                        .getKeyStore()
                        .getEntry(TEST_CERT_ALIAS, new KeyStore.PasswordProtection(KEYSTORE_PASSWORD.toCharArray()));
        Assertions.assertThat(privateKeyEntry).isNotNull();

        Certificate certificate = privateKeyEntry.getCertificate();
        Assertions.assertThat(certificate).isNotNull();

        final String certAsPEM = convertCertToPEM(certificate.getEncoded());
        Assertions.assertThat(certAsPEM)
                .isNotNull()
                .isNotEmpty()
                .isEqualToIgnoringWhitespace(replaceNewLines(result.get("cert").asString()));

        PrivateKey privateKey = privateKeyEntry.getPrivateKey();
        Assertions.assertThat(privateKey).isNotNull();
    }

    private String replaceNewLines(final String string) {
        return string
            .replaceAll("\r\n", "") // Windows Line Endings
            .replaceAll("\n", "");  // Linux / Unix Line Endings
    }

    private String convertCertToPEM(final byte[] encodedCert) {
        return  ""
                .concat(BEGIN_CERT)
                .concat(Base64.encode(encodedCert))
                .concat(END_CERT);
    }
}
