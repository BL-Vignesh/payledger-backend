package com.bridgelabz.payledger;

import com.bridgelabz.payledger.repository.AccountRepository;
import com.bridgelabz.payledger.repository.AppUserRepository;
import com.bridgelabz.payledger.repository.BalanceSnapshotRepository;
import com.bridgelabz.payledger.repository.FraudCaseRepository;
import com.bridgelabz.payledger.repository.GatewayWebhookLogRepository;
import com.bridgelabz.payledger.repository.HoldRepository;
import com.bridgelabz.payledger.repository.JournalEntryRepository;
import com.bridgelabz.payledger.repository.KnownPayeeRepository;
import com.bridgelabz.payledger.repository.MerchantQrRepository;
import com.bridgelabz.payledger.repository.MerchantRepository;
import com.bridgelabz.payledger.repository.PaymentIntentRepository;
import com.bridgelabz.payledger.repository.PinOtpChallengeRepository;
import com.bridgelabz.payledger.repository.PostingRepository;
import com.bridgelabz.payledger.repository.ProfileKycRepository;
import com.bridgelabz.payledger.repository.SagaStepLogRepository;
import com.bridgelabz.payledger.repository.StatementRequestRepository;
import com.bridgelabz.payledger.repository.TierRepository;
import com.bridgelabz.payledger.repository.TransferRepository;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

@SpringBootTest
@ActiveProfiles("test")
class PayledgerApplicationTests {

	@MockitoBean
	AppUserRepository appUserRepository;

	@MockitoBean
	TierRepository tierRepository;

	@MockitoBean
	AccountRepository accountRepository;

	@MockitoBean
	BalanceSnapshotRepository balanceSnapshotRepository;

	@MockitoBean
	JournalEntryRepository journalEntryRepository;

	@MockitoBean
	PostingRepository postingRepository;

	@MockitoBean
	PaymentIntentRepository paymentIntentRepository;

	@MockitoBean
	GatewayWebhookLogRepository gatewayWebhookLogRepository;

	@MockitoBean
	HoldRepository holdRepository;

	@MockitoBean
	TransferRepository transferRepository;

	@MockitoBean
	SagaStepLogRepository sagaStepLogRepository;

	@MockitoBean
	KnownPayeeRepository knownPayeeRepository;

	@MockitoBean
	FraudCaseRepository fraudCaseRepository;

	@MockitoBean
	MerchantRepository merchantRepository;

	@MockitoBean
	MerchantQrRepository merchantQrRepository;

	@MockitoBean
	StatementRequestRepository statementRequestRepository;

	@MockitoBean
	ProfileKycRepository profileKycRepository;

	@MockitoBean
	PinOtpChallengeRepository pinOtpChallengeRepository;

	@Test
	void contextLoads() {
	}

}
