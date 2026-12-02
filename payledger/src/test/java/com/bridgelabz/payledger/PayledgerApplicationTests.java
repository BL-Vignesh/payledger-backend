package com.bridgelabz.payledger;

import com.bridgelabz.payledger.repository.AppUserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

@SpringBootTest
@ActiveProfiles("test")
class PayledgerApplicationTests {

	@MockitoBean
	AppUserRepository appUserRepository;

	@Test
	void contextLoads() {
	}

}
