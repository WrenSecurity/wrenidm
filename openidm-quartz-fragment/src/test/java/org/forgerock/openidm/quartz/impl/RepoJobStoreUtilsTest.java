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
package org.forgerock.openidm.quartz.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.File;
import java.io.Serializable;
import java.util.TimeZone;
import org.quartz.CronTrigger;
import org.quartz.JobDataMap;
import org.quartz.JobDetail;
import org.quartz.JobPersistenceException;
import org.quartz.SimpleTrigger;
import org.quartz.impl.calendar.WeeklyCalendar;
import org.quartz.jobs.NativeJob;
import org.testng.annotations.Test;

public class RepoJobStoreUtilsTest {

    @Test
    public void testDeserializeSchedulerJobs() throws Exception {
        // invoke context as parsed from the JSON schedule configuration
        final Object invokeContext = new ObjectMapper().readValue("{\"action\":\"reconcile\",\"int\":1,"
                + "\"long\":12345678901,\"big\":123456789012345678901234567890,\"double\":1.5,"
                + "\"boolean\":true,\"null\":null,\"list\":[1,\"a\",{\"key\":\"value\"}]}", Object.class);

        for (Class<?> jobClass : new Class<?>[] { SchedulerServiceJob.class, StatefulSchedulerServiceJob.class }) {
            final JobDetail job = new JobDetail("job", "scheduler", jobClass);
            final JobDataMap jobData = new JobDataMap();
            jobData.put(ScheduledService.CONFIGURED_INVOKE_SERVICE, "org.forgerock.openidm.sync");
            jobData.put(ScheduledService.CONFIGURED_INVOKE_CONTEXT, invokeContext);
            job.setJobDataMap(jobData);

            final JobDetail result = (JobDetail) roundTrip(job);

            assertThat(result.getJobClass()).isEqualTo(jobClass);
            assertThat(result.getJobDataMap().get(ScheduledService.CONFIGURED_INVOKE_CONTEXT))
                    .isEqualTo(invokeContext);
        }
    }

    @Test
    public void testDeserializeSchedulerTriggers() throws Exception {
        final CronTrigger cronTrigger = new CronTrigger("trigger", "scheduler", "0 0/5 * * * ?");
        cronTrigger.setTimeZone(TimeZone.getTimeZone("Europe/Prague"));
        cronTrigger.computeFirstFireTime(null);
        final CronTrigger cronResult = (CronTrigger) roundTrip(cronTrigger);
        assertThat(cronResult.getCronExpression()).isEqualTo("0 0/5 * * * ?");
        assertThat(cronResult.getTimeZone()).isEqualTo(TimeZone.getTimeZone("Europe/Prague"));
        assertThat(cronResult.getNextFireTime()).isEqualTo(cronTrigger.getNextFireTime());

        final SimpleTrigger simpleTrigger = new SimpleTrigger("trigger", "scheduler");
        simpleTrigger.computeFirstFireTime(null);
        assertThat(((SimpleTrigger) roundTrip(simpleTrigger)).getNextFireTime())
                .isEqualTo(simpleTrigger.getNextFireTime());
    }

    @Test
    public void testDeserializeRejectsQuartzJobClass() throws Exception {
        final JobDetail job = new JobDetail("job", "scheduler", NativeJob.class);
        job.getJobDataMap().put(NativeJob.PROP_COMMAND, "id");

        assertDeserializationRejected(job);
    }

    @Test
    public void testDeserializeRejectsOtherClasses() throws Exception {
        final JobDetail job = new JobDetail("job", "scheduler", SchedulerServiceJob.class);
        job.getJobDataMap().put("file", new File("/etc/passwd"));
        assertDeserializationRejected(job);

        // calendars are not used by the scheduler
        assertDeserializationRejected(new WeeklyCalendar());
    }

    private static Object roundTrip(Serializable object) throws JobPersistenceException {
        return RepoJobStoreUtils.deserialize(RepoJobStoreUtils.serialize(object));
    }

    private static void assertDeserializationRejected(Serializable object) throws JobPersistenceException {
        final String serialized = RepoJobStoreUtils.serialize(object);
        assertThatThrownBy(() -> RepoJobStoreUtils.deserialize(serialized))
                .isInstanceOf(JobPersistenceException.class)
                .hasMessageContaining("REJECTED");
    }

}
