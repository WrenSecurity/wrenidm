/*
 * DO NOT ALTER OR REMOVE COPYRIGHT NOTICES OR THIS HEADER.
 *
 * Copyright (c) 2012 ForgeRock AS. All Rights Reserved
 * Portions Copyright 2018-2026 Wren Security.
 *
 * The contents of this file are subject to the terms
 * of the Common Development and Distribution License
 * (the License). You may not use this file except in
 * compliance with the License.
 *
 * You can obtain a copy of the License at
 * http://forgerock.org/license/CDDLv1.0.html
 * See the License for the specific language governing
 * permission and limitations under the License.
 *
 * When distributing Covered Code, include this CDDL
 * Header Notice in each file and include the License file
 * at http://forgerock.org/license/CDDLv1.0.html
 * If applicable, add the following below the CDDL Header,
 * with the fields enclosed by brackets [] replaced by
 * your own identifying information:
 * "Portions Copyrighted [year] [name of copyright owner]"
 */
package org.forgerock.openidm.quartz.impl;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.ObjectInputFilter;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.io.Serializable;

import org.forgerock.util.encode.Base64;
import org.quartz.JobPersistenceException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class RepoJobStoreUtils {

    private static final Logger logger = LoggerFactory.getLogger(RepoJobStoreUtils.class);

    /**
     * Classes allowed in the serialized scheduler state: the Quartz job and trigger types used by the
     * scheduler, its job classes and JDK value types. Everything else, such as the job classes shipped
     * with Quartz, is rejected.
     */
    private static final ObjectInputFilter ALLOWED_CLASSES = ObjectInputFilter.Config.createFilter(
            "org.quartz.JobDetail;org.quartz.JobDataMap;org.quartz.utils.DirtyFlagMap;"
            + "org.quartz.utils.StringKeyDirtyFlagMap;org.quartz.Trigger;org.quartz.CronTrigger;"
            + "org.quartz.SimpleTrigger;org.quartz.CronExpression;"
            + "org.forgerock.openidm.quartz.impl.SchedulerServiceJob;"
            + "org.forgerock.openidm.quartz.impl.StatefulSchedulerServiceJob;"
            + "java.lang.*;java.util.*;java.math.*;sun.util.calendar.ZoneInfo;!*");

    private static ObjectInputFilter.Status checkInput(ObjectInputFilter.FilterInfo info) {
        final ObjectInputFilter.Status status = ALLOWED_CLASSES.checkInput(info);
        if (status == ObjectInputFilter.Status.REJECTED) {
            logger.warn("Rejected class {} in the scheduler state read from the repository",
                    info.serialClass().getName());
        }
        return status;
    }

    /**
     * Converts a serializable object into a String.
     * 
     * @param   object
     *          The object to serialize.
     *
     * @return  A string representation of object, in Base64-encoded, serialized
     *          form.
     *
     * @throws  JobPersistenceException
     *          If the job information cannot be serialized.
     */
    public static String serialize(Serializable object)
    throws JobPersistenceException {
        try {
            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            ObjectOutputStream oos = new ObjectOutputStream(baos);

            oos.writeObject(object);
            oos.flush();
            oos.close();

            return Base64.encode(baos.toByteArray());
        } catch (Exception e) {
            throw new JobPersistenceException(e.getMessage(), e);
        }
    }
    
    /**
     * Converts a String representation of a serialized object back
     * into an object.
     * 
     * @param   str
     *          The representation of the serialized object.
     *
     * @return  The de-serialized object.
     *
     * @throws  JobPersistenceException
     *          If the serialized job information is corrupt or malformed.
     */
    public static Object deserialize(String str)
    throws JobPersistenceException {
        try {
            byte[] bytes = Base64.decode(str);

            if (bytes == null) {
                bytes = new byte[0];
            }

            ObjectInputStream ois = new ObjectInputStream(new ByteArrayInputStream(bytes));
            ois.setObjectInputFilter(RepoJobStoreUtils::checkInput);
            Object o = ois.readObject();
            ois.close();

            return o;
        } catch (Exception e) {
            throw new JobPersistenceException(e.getMessage(), e);
        }
    }
}
