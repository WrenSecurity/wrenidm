/*
 * The contents of this file are subject to the terms of the Common Development and
 * Distribution License (the License). You may not use this file except in compliance with the
 * License.
 *
 * You can obtain a copy of the License at legal/CDDLv1.1.txt. See the License for the
 * specific language governing permission and limitations under the License.
 *
 * When distributing Covered Software, include this CDDL Header Notice in each file and include
 * the License file at legal/CDDLv1.1.txt. If applicable, add the following below the CDDL
 * Header, with the fields enclosed by brackets [] replaced by your own identifying
 * information: "Portions copyright [year] [name of copyright owner]".
 *
 * Copyright 2026 Wren Security. All rights reserved.
 */

/**
 * Tests against policy.js.
 */
exports.test = () => {
    const policySource = readResource("bin/defaults/script/policy.js");

    testCannotContainOthers();
    testValidEmailAddressFormat();

    function testCannotContainOthers() {
        const properties = {
            password: {
                type: "string",
                policies: [{
                    policyId: "cannot-contain-others",
                    params: { disallowedFields: ["userName", "givenName", "sn"] }
                }]
            }
        };
        [
            ["Password1", "jdoe", "John", false],
            ["Passw0rdJohn", "jdoe", "John", true],
            ["Passw0rdjohn", "jdoe", "John", false],
            ["Secret1jdoe", "jdoe", "John", true],
            // names are compared as plain text, not as regular expressions
            ["Password1", "jdoe", ".", false],
            ["Pass.word1", "jdoe", ".", true],
            ["Password1", "jdoe", "(", false],
            [`${"a".repeat(40)}!`, "jdoe", "(a+)+$", false]
        ].forEach(([password, userName, givenName, expectFailure]) => {
            const failed = validateUser(properties, { password, userName, givenName, sn: "Doe" })
                    .includes("CANNOT_CONTAIN_OTHERS");
            assertEquals(failed, expectFailure,
                    `cannot-contain-others failure for password '${password}' and givenName '${givenName}'`);
        });
    }

    function testValidEmailAddressFormat() {
        const properties = {
            mail: {
                type: "string",
                policies: [{ policyId: "valid-email-address-format" }]
            }
        };
        const localPart = (length) => "a".repeat(length);
        [
            ["john.doe@example.com", false],
            ["john.doe", true],
            [`${localPart(242)}@example.com`, false],
            [`${localPart(243)}@example.com`, true],
            // long values are rejected without evaluating the regular expression
            ["@".repeat(1200), true]
        ].forEach(([mail, expectFailure]) => {
            const failed = validateUser(properties, { mail }).includes("VALID_EMAIL_ADDRESS_FORMAT");
            assertEquals(failed, expectFailure, `valid-email-address-format failure for mail of length ${mail.length}`);
        });
    }

    /**
     * Runs policy.js as the policy service does, validating the user against a managed user schema
     * with the given properties, and returns the names of the failed policy requirements.
     */
    function validateUser(properties, user) {
        // request, resources and openidm are read by policy.js
        const request = {
            method: "action",
            action: "validateObject",
            resourcePath: "managed/user/*",
            content: user
        };
        const resources = [];
        const openidm = {
            isEncrypted: () => false,
            read: (resourcePath) => {
                if (resourcePath !== "config/managed") {
                    throw { message: `unexpected read of ${resourcePath}` };
                }
                return { objects: [{ name: "user", schema: { properties } }] };
            }
        };
        return eval(policySource).failedPolicyRequirements
                .map((failure) => failure.policyRequirements.map((requirement) => requirement.policyRequirement))
                .reduce((names, failureNames) => names.concat(failureNames), []);
    }

    function readResource(path) {
        const stream = java.lang.Thread.currentThread().getContextClassLoader().getResourceAsStream(path);
        try {
            return String(new java.lang.String(stream.readAllBytes(), "UTF-8"));
        } finally {
            stream.close();
        }
    }

    function assertEquals(actual, expected, description) {
        if (actual !== expected) {
            throw { message: `${description}: expected ${expected}, got ${actual}` };
        }
    }
};
