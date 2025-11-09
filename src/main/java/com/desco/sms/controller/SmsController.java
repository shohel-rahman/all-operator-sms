package com.desco.sms.controller;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.desco.sms.service.BlSmsService;
import com.desco.sms.service.GpSmsService;
import com.desco.sms.service.RobiSmsService;
import com.desco.sms.service.TeletalkSmsService;

import lombok.extern.log4j.Log4j2;

@RestController
@Log4j2
@EnableScheduling
@RequestMapping("/sms/api")
public class SmsController {

	@Value("${teletalk.operator.active}")
	private boolean isTeletalkActive;
	@Value("${gp.operator.active}")
	private boolean isGpActive;
	@Value("${robi.operator.active}")
	private boolean isRobiActive;
	@Value("${banglalink.operator.active}")
	private boolean isBanglalinkActive;

	@Autowired
	GpSmsService gpService;
	@Autowired
	BlSmsService banglalinkSerivce;
	@Autowired
	TeletalkSmsService teletalkService;
	@Autowired
	RobiSmsService robiSmsService;


//	@Scheduled(cron = "*/2 * 7-22 * * *")
//	@Scheduled(cron = "${teletalk.send.schedule.group}", initialDelay = 203000)
	@Scheduled(fixedRateString = "${teletalk.send.schedule.group}", initialDelay = 203000)
	@PostMapping("/teletalk/group")
	public void triggerTeletalkGroup() {
		if (isTeletalkActive) {
			teletalkService.operateTeletalk("G");
		}
	}
	
//	@Scheduled(cron = "${teletalk.send.schedule.single}", initialDelay = 184000)
	@Scheduled(fixedRateString = "${teletalk.send.schedule.single}", initialDelay = 184000)
	@PostMapping("/teletalk/single")
	public void triggerTeletalkSingle() {
		if (isTeletalkActive) {
			teletalkService.operateTeletalk("S");
		}
	}

	
//	@Scheduled(cron = "*/2 * * * * *")
//	@Scheduled(cron = "${banglalink.send.schedule.group}", initialDelay = 145000)
	@Scheduled(fixedRateString = "${banglalink.send.schedule.group}", initialDelay = 145000)
	@PostMapping("/banglalink/group")
	public void triggerBanglalinkGroup() {
		if (isBanglalinkActive) {
			banglalinkSerivce.operateBanglalink("G");
		}
	}
	
//	@Scheduled(cron = "${banglalink.send.schedule.single}", initialDelay = 125000)
	@Scheduled( fixedRateString =  "${banglalink.send.schedule.single}", initialDelay = 125000)
	@PostMapping("/banglalink/single")
	public void triggerBanglalinkSingle() {
		if (isBanglalinkActive) {
			banglalinkSerivce.operateBanglalink("S");
		}
	}
	
//	@Scheduled(cron = "*/3 * 7-22 * * *")
//	@Scheduled(cron = "${gp.send.schedule.single}", initialDelay = 2000)
	@Scheduled(fixedRateString = "${gp.send.schedule.single}", initialDelay = 2000)
	@PostMapping("/gp/single")
	public void triggerGp() {
		if (isGpActive) {
			gpService.operateGp("S");
		}
	}

//	@Scheduled(cron = "${gp.send.schedule.group}", initialDelay = 22000)
	@Scheduled(fixedRateString = "${gp.send.schedule.group}", initialDelay = 22000)
	@PostMapping("/gp/group")
	public void triggerGpGroup() {
		if (isGpActive) {
			gpService.operateGp("G");
		}
	}
	
//	@Scheduled(cron = "${robi.send.schedule.single}", initialDelay = 63000)
	@Scheduled(fixedRateString = "${robi.send.schedule.single}", initialDelay = 63000)
	@PostMapping("/robi/single")
	public void triggerRobiSingle() {
		if (isRobiActive) {
			robiSmsService.operateRobi("S");
		}
	}

//	@Scheduled(cron = "${robi.send.schedule.group}", initialDelay = 87000)
	@Scheduled(fixedRateString = "${robi.send.schedule.group}", initialDelay = 87000)
	@PostMapping("/robi/group")
	public void triggerRobiGroup() {
		if (isRobiActive) {
			robiSmsService.operateRobi("G");
		}
	}	
}
