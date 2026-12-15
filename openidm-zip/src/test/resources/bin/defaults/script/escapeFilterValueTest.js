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
 * Tests against escapeFilterValue.js.
 */
exports.test = () => {
    const escapeFilterValue = require("escapeFilterValue");

    [
        ["jdoe", "jdoe"],
        ["", ""],
        ["a\"b", "a\\\"b"],
        ["a'b", "a\\'b"],
        ["a\\b", "a\\\\b"],
        ["a\\\"b", "a\\\\\\\"b"],
        ["a\\", "a\\\\"],
        ["z\" or /userName eq \"idmadmin", "z\\\" or /userName eq \\\"idmadmin"],
        ["(/userName pr)", "(/userName pr)"],
        [42, "42"]
    ].forEach(([value, expected]) => {
        const result = escapeFilterValue(value);
        if (result !== expected) {
            throw { message: `escapeFilterValue failed for <${value}>, got <${result}>, expected <${expected}>` };
        }
    });
};
