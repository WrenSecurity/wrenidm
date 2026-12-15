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
 * Escape a value for use inside a quoted query filter string literal, so that it cannot change the
 * structure of the filter. Escapes the backslash and both quote characters, so the result is safe
 * inside "..." as well as '...'.
 *
 * @param {*} value value to escape (converted to a string)
 * @returns {string} escaped value, without the surrounding quotes
 */
module.exports = function escapeFilterValue(value) {
    return String(value).replace(/[\\"']/g, "\\$&");
};
