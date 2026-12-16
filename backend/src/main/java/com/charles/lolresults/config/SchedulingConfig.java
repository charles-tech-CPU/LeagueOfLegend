package com.charles.lolresults.config;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/** Taches planifiees (import automatique Leaguepedia), coupees avec LEAGUEPEDIA_AUTO_IMPORT=false. */
@Configuration
@EnableScheduling
@ConditionalOnProperty(name = "app.leaguepedia.auto-import.enabled", havingValue = "true")
public class SchedulingConfig {}
