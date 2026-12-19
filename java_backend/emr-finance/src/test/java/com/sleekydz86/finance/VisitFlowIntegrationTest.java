package com.sleekydz86.finance;

import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

@SpringBootTest(classes = EmrFinanceApplicationTests.TestApp.class)
@ActiveProfiles("test")
class VisitFlowIntegrationTest extends VisitFlowScenarios {
}
