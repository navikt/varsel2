package no.nav.varsel.tvarsel001.jms.consumer;

import no.nav.varsel.consumer.dkif.HentDigitalKontaktinformasjonConsumer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.test.context.TestPropertySource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

@ExtendWith(OutputCaptureExtension.class)
@TestPropertySource(properties = "spring.jackson.deserialization.fail-on-null-for-primitives=true")
class HentDigitalKontaktinformasjonConsumerTest extends AbstractConsumerJmsTest {

	@Autowired
	private HentDigitalKontaktinformasjonConsumer hentDigitalKontaktinformasjonConsumer;

	@Test
	void shouldNotLogPersonnummerWhenDeserializationFails(CapturedOutput output) {
		stubDigdirLessHappy();

		var exception = assertThrows(RuntimeException.class,
				() -> hentDigitalKontaktinformasjonConsumer.hentDigitalKontaktinformasjon("12345678901"));

		assertThat(exception)
				.hasMessageStartingWith("Unable to process HttpMessage:")
				.hasMessageContaining("FAIL_ON_NULL_FOR_PRIMITIVES")
				.hasNoCause();

		LoggerFactory.getLogger(HentDigitalKontaktinformasjonConsumerTest.class)
				.error("Failed to fetch digital contact information", exception);

		assertThat(output.getAll())
				.contains("Failed to fetch digital contact information")
				.contains(exception.getMessage())
				.doesNotContainPattern("\\d{11}");
	}

}