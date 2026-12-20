/*
 * SPDX-License-Identifier: MIT
 * BuildInfo.java - the build counter and the build time of the reasoner, read from build-info.properties.
 */
package org.w3id.conjectures;

import java.io.InputStream;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.Properties;

/**
 * What the build says about itself: the compile counter, which makes the last part of the version ({@code 2.0.<counter>}),
 * and the time of the build as it is shown in the log and in test reports. The values come from the resource
 * {@code build-info.properties}, which only a build writes: without it the counter is -1 and the time is null.
 *
 * <p>Place in the model: read once by the constructor of {@link DecDataset}. Immutable.
 *
 * @param counter the build counter, -1 if the resource or the counter is absent
 * @param time the build time, e.g. "13 Sep 2025 18:42:10 CEST"; the ISO text as it is if it cannot be parsed; null if the resource has none
 */
record BuildInfo(int counter, String time) {
	private static final String BUILD_INFO_RESOURCE = "build-info.properties";
	/** Time zone the build time is shown in. */
	private static final ZoneId BUILD_ZONE = ZoneId.of("Europe/Rome");
	private static final DateTimeFormatter BUILD_FMT =
		DateTimeFormatter.ofPattern("dd MMM yyyy HH:mm:ss z", Locale.ENGLISH);

	/**
	 * Reads the build counter and time from build-info.properties, if the resource exists; any failure leaves the defaults.
	 *
	 * @return what the build says about itself
	 */
	static BuildInfo read() {
		int counter = -1;
		String time = null;
		Properties p = new Properties();
		try (InputStream in = Thread.currentThread()
			.getContextClassLoader()
			.getResourceAsStream(BUILD_INFO_RESOURCE)) {

			if (in == null) {
				return new BuildInfo(counter, time);
			}
			p.load(in);

			String c = p.getProperty("compile.counter");
			String t = p.getProperty("build.time");

			if (c != null) {
				try {
					counter = Integer.parseInt(c.trim());
				} catch (NumberFormatException e) {
					// keep the default, -1
				}
			}
			if (t != null) {
				try {
					OffsetDateTime odt = OffsetDateTime.parse(t.trim());
					ZonedDateTime zdt = odt.atZoneSameInstant(BUILD_ZONE);
					time = BUILD_FMT.format(zdt);
				} catch (Exception ignore) {
					// if parsing fails, keep the ISO text as it is
					time = t;
				}
			}
		} catch (Exception e) {
			// keep the defaults
		}
		return new BuildInfo(counter, time);
	}
}
