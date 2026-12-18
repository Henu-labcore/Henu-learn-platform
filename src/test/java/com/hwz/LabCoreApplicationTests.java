package com.hwz;

import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.TestPropertySource;

@SpringBootTest
@TestPropertySource(properties = "labcore.recommendation.warmup-enabled=false")
class LabCoreApplicationTests {


}
