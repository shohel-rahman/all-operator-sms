package com.desco.sms.controller;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.desco.sms.service.BlDeliveryService;
import com.desco.sms.service.GpDeliveryService;
import com.desco.sms.service.RobiDeliveryService;

import lombok.extern.log4j.Log4j2;

@RestController
@Log4j2
@EnableScheduling
@RequestMapping("/sms/delivery/api")
public class DeliveryStatusController {
	@Value("${banglalink.dlr.active}")
	private boolean blDeliveryActive;
	@Value("${robi.dlr.active}")
	private boolean robiDeliveryActive;
	@Value("${gp.dlr.active}")
	private boolean gpDeliveryActive;
	
	@Autowired
	BlDeliveryService banglalinkDeliveryService;
	@Autowired
	RobiDeliveryService robiDeliveryService;
	@Autowired
	GpDeliveryService gpDeliveryService;
	
//	@Scheduled(cron = "${gp.dlr.schedule}", initialDelay = 42000)
	@Scheduled(fixedRateString = "${gp.dlr.schedule}", initialDelay = 42000)
	@PostMapping("/gp")
	public void triggerGp() {
		if(gpDeliveryActive)
			gpDeliveryService.checkGpDelivery();
	}
	
//	@Scheduled(cron = "${robi.dlr.schedule}", initialDelay = 107000)
	@Scheduled(fixedRateString =  "${robi.dlr.schedule}", initialDelay = 107000)
	@PostMapping("/robi")
	public void triggerRobi() {
		if(robiDeliveryActive)
			robiDeliveryService.checkRobiDelivery();
	}

	
//	@Scheduled(cron = "${banglalink.dlr.schedule}", initialDelay = 166000)
	@Scheduled(fixedRateString = "${banglalink.dlr.schedule}", initialDelay = 166000)
	@PostMapping("/banglalink")
	public void triggerBanglalink() {
		if(blDeliveryActive)
			banglalinkDeliveryService.checkBlDelivery();
	}

}
