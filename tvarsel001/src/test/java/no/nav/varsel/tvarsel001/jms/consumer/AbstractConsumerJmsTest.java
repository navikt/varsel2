package no.nav.varsel.tvarsel001.jms.consumer;

import jakarta.jms.Message;
import jakarta.jms.Queue;
import jakarta.xml.bind.JAXBElement;
import no.nav.melding.virksomhet.varsel.v1.varsel.XMLVarsel;
import no.nav.varsel.repo.VarselbestillingRepo;
import no.nav.varsel.tvarsel001.jms.config.JmsConsumerTestConfig;
import no.nav.varsel.tvarsel001.jms.xml.JmsReply;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.cache.CacheManager;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.http.HttpStatus;
import org.springframework.jms.core.JmsTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionCallbackWithoutResult;
import org.springframework.transaction.support.TransactionTemplate;
import org.wiremock.spring.ConfigureWireMock;
import org.wiremock.spring.EnableWireMock;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.stubFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.client.WireMock.urlMatching;
import static no.nav.varsel.consumer.config.cache.LokalCacheConfig.DOKMET_CACHE;
import static no.nav.varsel.tvarsel001.service.service.to.BestillVarselTo.VARSELBESTILLING_ID;
import static org.springframework.http.HttpHeaders.CONTENT_TYPE;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.http.HttpStatus.OK;
import static org.springframework.http.MediaType.APPLICATION_JSON_VALUE;

@SpringBootTest(classes = JmsConsumerTestConfig.class)
@ActiveProfiles({"itest"})
@ComponentScan
@EnableWireMock()
public abstract class AbstractConsumerJmsTest {

	@Autowired
	protected JmsTemplate jmsTemplate;

	@Autowired
	protected Queue bestillServicemeldingQueue;

	@Autowired
	protected Queue backoutQueue;

	@Autowired
	protected Queue bestillServicemeldingFunksjonellFeilQueue;

	@Autowired
	private Queue testReplyQueue;

	@Autowired
	protected VarselbestillingRepo varselbestillingRepo;

	@Autowired
	public CacheManager cacheManager;

	@Autowired
	private TransactionTemplate transactionTemplate;

	@BeforeEach
	public void setUp() {
		stubNaisTexasToken();
	}

	@AfterEach
	public void tearDown() {
		clearCacher();
		varselbestillingRepo.deleteAll();
		drainQueue(testReplyQueue);
	}

	private void drainQueue(Queue queue) {
		while (jmsTemplate.receiveAndConvert(queue) != null) {
			// drain lingering messages between tests
		}
	}

	private void clearCacher() {
		cacheManager.getCache(DOKMET_CACHE).clear();
	}

	protected JmsReply sendMessage(Queue queue, JAXBElement<?> message) {
		transactionTemplate.execute(new TransactionCallbackWithoutResult() {
			@Override
			protected void doInTransactionWithoutResult(TransactionStatus transactionStatus) {
				jmsTemplate.convertAndSend(queue, message, message1 -> {
					message1.setJMSReplyTo(testReplyQueue);
					return message1;
				});
			}
		});
		return transactionTemplate.execute(transactionStatus -> receive(testReplyQueue));
	}

	protected JmsReply sendMessageWithVarselbestillingId(Queue queue, JAXBElement<?> message, String varselbestillingId) {
		transactionTemplate.execute(new TransactionCallbackWithoutResult() {
			@Override
			protected void doInTransactionWithoutResult(TransactionStatus transactionStatus) {
				jmsTemplate.convertAndSend(queue, message, message1 -> {
					message1.setJMSReplyTo(testReplyQueue);
					message1.setStringProperty(VARSELBESTILLING_ID, varselbestillingId);
					return message1;
				});
			}
		});
		return transactionTemplate.execute(transactionStatus -> receive(testReplyQueue));
	}

	@SuppressWarnings("unchecked")
	protected <T> T receive(Queue queue) {
		Object response = transactionTemplate.execute(transactionStatus -> jmsTemplate.receiveAndConvert(queue));
		if (response instanceof JAXBElement) {
			response = ((JAXBElement) response).getValue();
		} else if (response instanceof JmsReply || response instanceof XMLVarsel) {
			return (T) response;
		} else {
			if (response == null) {
				return null;
			} else {
				throw new UnsupportedOperationException("receive: response er ikke en håndterbar type. type=" + response.getClass());
			}
		}
		return (T) response;
	}

	protected Message sendMessageAndListenToResponseOnTechnicalBoq(Queue queue, JAXBElement<?> message) {
		transactionTemplate.execute(new TransactionCallbackWithoutResult() {
			@Override
			protected void doInTransactionWithoutResult(TransactionStatus transactionStatus) {
				jmsTemplate.convertAndSend(queue, message);
			}
		});
		return transactionTemplate.execute(t -> jmsTemplate.receive(backoutQueue));
	}

	protected Message sendMessageAndListenToResponseOnFunctionalBoq(Queue queue, JAXBElement<?> message) {
		transactionTemplate.execute(new TransactionCallbackWithoutResult() {
			@Override
			protected void doInTransactionWithoutResult(TransactionStatus transactionStatus) {
				jmsTemplate.convertAndSend(queue, message);
			}
		});
		return transactionTemplate.execute(t -> jmsTemplate.receive(bestillServicemeldingFunksjonellFeilQueue));
	}

	protected void isOk(JmsReply response) {
		assertTrue(response != null && response.isOk());
	}

	public void stubDokmet() {
		stubFor(get(urlMatching("/rest/varselinfo/Gruppeaktivitet"))
				.willReturn(aResponse()
						.withStatus(OK.value())
						.withHeader(CONTENT_TYPE, APPLICATION_JSON_VALUE)
						.withBodyFile("dokmet/varselinfo-happy.json")));
	}

	public void stubDokmet(HttpStatus httpStatus) {
		stubFor(get(urlEqualTo("/rest/varselinfo/IndividuellSamtale"))
				.willReturn(aResponse()
						.withStatus(httpStatus.value())
						.withHeader(CONTENT_TYPE, APPLICATION_JSON_VALUE)
						.withBody("{\"detail\":\"Testfeil fra Dokmet\"}")));
	}

	public void stubNaisTexasToken() {
		stubFor(post("/nais-texas")
				.willReturn(aResponse()
						.withStatus(OK.value())
						.withHeader(CONTENT_TYPE, APPLICATION_JSON_VALUE)
						.withBodyFile("nais-texas/token_response.json")));
	}

	public void stubDigdir() {
		stubFor(post("/digdir-krr-proxy/rest/v1/personer?inkluderSikkerDigitalPost=true")
				.willReturn(aResponse()
						.withStatus(OK.value())
						.withHeader(CONTENT_TYPE, APPLICATION_JSON_VALUE)
						.withBodyFile("digdir/dki-digipost-happy.json")));
	}

	public void stubDigdirLessHappy() {
		stubFor(post("/digdir-krr-proxy/rest/v1/personer?inkluderSikkerDigitalPost=true")
			.willReturn(aResponse()
				.withStatus(OK.value())
				.withHeader(CONTENT_TYPE, APPLICATION_JSON_VALUE)
				.withBodyFile("digdir/dki-digipost-missing-information.json")));
	}

	public void stubPdl() {
		stubFor(post("/pdl")
				.willReturn(aResponse()
						.withStatus(OK.value())
						.withHeader(CONTENT_TYPE, APPLICATION_JSON_VALUE)
						.withBodyFile("pdl/pdl-aktoerid-happy.json")));
	}

	public void stubPdl(HttpStatus httpStatus) {
		stubFor(post("/pdl")
				.willReturn(aResponse()
						.withStatus(httpStatus.value())
						.withHeader(CONTENT_TYPE, APPLICATION_JSON_VALUE)
						.withBody("{\"detail\":\"Testfeil fra PDL\"}")));
	}
}