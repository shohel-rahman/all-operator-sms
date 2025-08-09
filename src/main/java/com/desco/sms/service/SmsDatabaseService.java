package com.desco.sms.service;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import com.desco.sms.model.SmsModel;
import com.desco.sms.repository.SmsRepository;
import lombok.extern.log4j.Log4j2;

@Service
@Log4j2
public class SmsDatabaseService {
	@Value("${sms.delivery.waiting.minute}")
	private int deliveryWaitMinute;
	@Value("${sms.maximum.days}")
	private int smsMaxAge;
	
	@Autowired
	SmsRepository smsRepository;
	
	public List<SmsModel> getSentSms(String operator, int rowCount){
		List<SmsModel> sentSms;
		long startTime = 0;
		startTime = System.currentTimeMillis();
		
		sentSms =  smsRepository.findSentSms(operator, Integer.toUnsignedLong(rowCount), deliveryWaitMinute);
		
		if (Objects.nonNull(sentSms) && sentSms.size() > 0) {
			log.info("(" + operator + ") " + sentSms.size() + " SMS pulled for DLR checking in "
					+ (System.currentTimeMillis() - startTime) + "ms");
			
			startTime = System.currentTimeMillis();
			int rowsUpdated = updateDeliveryCheckStatus("DLR CHECKING", sentSms);
			
			if (rowsUpdated == sentSms.size()) {
				log.info("(" + operator + ") " + " DLR Check status updated in "+ (System.currentTimeMillis() - startTime) + "ms");
				return sentSms;
			} else {
				log.warn("(" + operator + ") " + " Number of rows fetched and DLR check updated is not equal");
				
				return null;
			}
		}
		else {
			log.info("(" + operator + ") " + " No SMS pulled from DB");
			return null;
		}		
	}
	
	private int updateDeliveryCheckStatus(String status, List<SmsModel> smsForDeliveryCheck) {
		for (SmsModel deliverySms : smsForDeliveryCheck) {
			deliverySms.setHandsetDelivery(status);
		}
		int rowsUpdted=-1;
		rowsUpdted = smsRepository.saveAll(smsForDeliveryCheck).size();
		return rowsUpdted;
	}

	
	public List<SmsModel> getSingleSms(String operator, ArrayList<String> longCodes, ArrayList<String> shortCodes, int maxChunkSize){
		
		List<SmsModel> pulledSmsList;
		long startTime = 0;
		try {
			startTime = System.currentTimeMillis();
			pulledSmsList = smsRepository.findUnsentSms(longCodes, shortCodes, maxChunkSize, smsMaxAge);
			
			if (Objects.nonNull(pulledSmsList) && pulledSmsList.size() > 0) {
				log.info("(" + operator + ") " + pulledSmsList.size() + " single SMS pulled in "
						+ (System.currentTimeMillis() - startTime) + "ms");
				startTime = System.currentTimeMillis();
				int rowsUpdated = updatePullStatus(operator, pulledSmsList);
				if (rowsUpdated == pulledSmsList.size()) {
					log.info("(" + operator + ") " + " single SMS pull status updated in "+ (System.currentTimeMillis() - startTime) + "ms");
					return pulledSmsList;
				} else {
					log.warn("(" + operator + ") " + " Number of rows fetched and updated(Pull Statuss) is not equal");
					return null;
				}

			} else {
				log.info("(" + operator + ") " + " No SMS pulled from DB");
				return null;
			}
		} catch (Exception e) {
			log.warn("(" + operator + ") " + "Exception while getting single SMS from DB " + e.getMessage());
			e.printStackTrace();
			return null;
		}
	}
	
	public List<SmsModel> getGroupSms(String operator, ArrayList<String> longCodes, ArrayList<String> shortCodes,
			int maxChunkSize) {

		List<SmsModel> pulledSmsList;
		long startTime = 0;
		try {
			startTime = System.currentTimeMillis();
			pulledSmsList = smsRepository.fetchUnsentGroupSms(longCodes, shortCodes, maxChunkSize, smsMaxAge);
			
			if (Objects.nonNull(pulledSmsList) && pulledSmsList.size() > 0) {
				log.info("(" + operator + ") " + pulledSmsList.size() + " group SMS pulled in "
						+ (System.currentTimeMillis() - startTime) + "ms");
				startTime = System.currentTimeMillis();
				int rowsUpdated = updatePullStatus(operator, pulledSmsList);
				if (rowsUpdated == pulledSmsList.size()) {
					log.info("(" + operator + ") " + " group SMS pull status updated in "+ (System.currentTimeMillis() - startTime) + "ms");
					return pulledSmsList;
				} else {
					log.warn("(" + operator + ") " + " Number of rows fetched and updated(Pull Statuss) is not equal");
					return null;
				}

			} else {
				log.warn("(" + operator + ") " + " No SMS pulled from DB");
				return null;
			}
		} catch (Exception e) {
			log.warn("(" + operator + ") " + "Exception while getting group SMS from DB " + e.getMessage());
			e.printStackTrace();
			return null;
		}
	}
	
	public int updateHandsetDelivery(String operator, List<SmsModel> targetSmsList) {
		try {
			long startTime = System.currentTimeMillis();
			List<SmsModel> savedSms = smsRepository.saveAll(targetSmsList);
			log.info("(" + operator + ") " + "Updated handset_delivery of those SMS in "+ (System.currentTimeMillis() - startTime) +" ms");
			return savedSms.size();
		} catch (Exception e) {
			log.warn("(" + operator + ") " + "Exception while updating handset_delivery in SMS_QUEUE table ");
			e.printStackTrace();
			return -1;
		}
	}
	
	public int updateSentRelatedStatus(String operator, List<SmsModel> targetSmsList) {
		try {
			long startTime = System.currentTimeMillis();
			List<SmsModel> savedSms = smsRepository.saveAll(targetSmsList);
			log.info("(" + operator + ") " + "Updated sent_status, sent_date, operator_id, handset_delivery of those SMS in "+ (System.currentTimeMillis() - startTime) +" ms");
			return savedSms.size();
		} catch (Exception e) {
			log.warn("(" + operator + ") " + "Exception while updating sent_status, sent_date, operator_id, handset_delivery in SMS_QUEUE table ");
			e.printStackTrace();
			return -1;
		}
	}

	private int updatePullStatus(String operator, List<SmsModel> smsList) {
		for (SmsModel sms : smsList) {
			sms.setSenderId(operator);
			sms.setSentStatus("P");
			sms.setPullDate(LocalDateTime.now());
		}
		try {
			List<SmsModel> savedSms = smsRepository.saveAll(smsList);
			log.info("(" + operator + ") " + "sentStatus(P), senderId, pullDate updated of those rows");
			return savedSms.size();
		} catch (Exception e) {
			log.warn("(" + operator + ") " + "Exception while updating sentStatus(P), senderId, pullDate "
					+ e.getMessage());
			return -1;
		}
	}
}
