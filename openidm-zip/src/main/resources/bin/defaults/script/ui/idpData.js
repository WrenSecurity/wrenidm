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

(function () {

    /**
     * Returns the entries of the identity provider data of a managed user that may be linked to it:
     * entries of configured and enabled identity providers with a non-empty subject.
     *
     * @param {Object} idpData identity provider data of a managed user, keyed by provider name
     * @returns {Array} entries with the provider name, subject and raw profile
     */
    exports.getLinkableEntries = function(idpData) {
        if (!idpData) {
            return [];
        }
        const enabledProviderNames = getEnabledProviderNames();
        return Object.keys(idpData)
            .filter(provider => enabledProviderNames.includes(provider))
            .map(provider => ({ "provider": provider, "data": idpData[provider] }))
            .filter(entry => entry.data && entry.data.enabled !== false
                && typeof entry.data.subject === "string" && entry.data.subject.length > 0)
            .map(entry => ({
                "provider": entry.provider,
                "subject": entry.data.subject,
                "rawProfile": entry.data.rawProfile
            }));
    };

    function getEnabledProviderNames() {
        try {
            const configuredProviders = openidm.read("identityProviders");
            return (configuredProviders && configuredProviders.providers)
                ? configuredProviders.providers.map(provider => provider.name) : [];
        } catch (e) {
            return [];
        }
    }

}());
