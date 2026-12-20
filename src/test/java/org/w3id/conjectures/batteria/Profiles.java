/*
 * SPDX-License-Identifier: MIT
 * Profiles.java - declares the profiles a battery case runs in; one JUnit execution per profile.
 */
package org.w3id.conjectures.batteria;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.util.stream.Stream;

import org.junit.jupiter.api.extension.ExtensionContext;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.ArgumentsProvider;
import org.junit.jupiter.params.provider.ArgumentsSource;
import org.junit.jupiter.params.support.AnnotationConsumer;

/**
 * Marks a case method that takes a {@link Profile} and runs once per listed profile. The profiles are those of
 * the plan's matrix, plus IO wherever the plan runs IR ("every significant IR case is repeated in IO").
 */
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
@ParameterizedTest(name = "{displayName} [{0}]")
@ArgumentsSource(Profiles.Provider.class)
public @interface Profiles {
	/**
	 * The profiles the case runs in.
	 *
	 * @return the profiles
	 */
	Profile[] value();

	/** Supplies the declared profiles as arguments. */
	final class Provider implements ArgumentsProvider, AnnotationConsumer<Profiles> {
		/** The profiles read from the annotation. */
		private Profile[] profiles;

		@Override
		public void accept(Profiles annotation) {
			this.profiles = annotation.value();
		}

		@Override
		public Stream<? extends Arguments> provideArguments(ExtensionContext context) {
			return Stream.of(profiles).map(Arguments::of);
		}
	}
}
