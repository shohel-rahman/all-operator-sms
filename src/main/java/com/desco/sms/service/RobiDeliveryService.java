package com.desco.sms.service;

import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.util.UriComponentsBuilder;

import com.desco.sms.model.RobiDeliveryRequest;
import com.desco.sms.model.RobiDeliveryResponse;
import com.desco.sms.model.SmsDeliveryStatus;
import com.desco.sms.model.SmsModel;
import com.desco.sms.projection.MobileOperatorCode;
import com.desco.sms.repository.SmsDeliveryStatusRepository;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonMappingException;
import com.fasterxml.jackson.databind.ObjectMapper;

import lombok.extern.log4j.Log4j2;

@Service
@Log4j2
public class RobiDeliveryService {
	@Value("${robi.sender}")
	String smsSender;
	@Value("${robi.url}")
	String baseUrl;
	@Value("${robi.api.single.limit}")
	private int singleSmsLimit;
	@Value("${sms.fetch.multiplier.single}")
	private int fetchMultiplierSingle;
	
	@Autowired
	RobiTokenService robiToken = new RobiTokenService();
	@Autowired
	SmsDeliveryStatusRepository deliveryStatusRepo;
	@Autowired
	SmsDatabaseService smsDbService;
	
	static final String primaryOperator = MobileOperatorCode.ROBI.getShortName();
	
	public void checkRobiDelivery() {
		log.info("(" + primaryOperator + ") New Delivery Check cycle starting....");
		List<SmsModel> robiSmsForDeliveryCheck = new ArrayList<>();
		long startTime = System.currentTimeMillis();

		robiSmsForDeliveryCheck =  smsDbService.getSentSms(primaryOperator, singleSmsLimit*fetchMultiplierSingle);
		
		if(Objects.nonNull(robiSmsForDeliveryCheck) && robiSmsForDeliveryCheck.size()>0) {
			List<RobiDeliveryRequest> queryParamsForRequest;
			try {
				 queryParamsForRequest = checkDeliveryRequestFormatter(robiSmsForDeliveryCheck);
			} catch (Exception e) {
				 log.warn("(" + primaryOperator + ") " + "Exception while converting DLR Object to JSON");
				 e.printStackTrace();
				 return;
			}
//			System.out.println(queryParamsForRequest);
			Map<Long, String> deliveryResponseStamped = new HashMap<>();
			try {
				deliveryResponseStamped = callDeliveryApi(queryParamsForRequest);
			} catch (Exception e) {
				log.warn("(" + primaryOperator + ") " + "Exception while calling DLR API");
				 e.printStackTrace();
				 return;
			}
			
			Map<Long, RobiDeliveryResponse> robiDeliveryResponseStamped = new HashMap<>();
			try {
				robiDeliveryResponseStamped = decodeRawResponse(deliveryResponseStamped);
			} catch (Exception e) {
				log.warn("(" + primaryOperator + ") Exception while decoding DLR check API response");
				e.printStackTrace();
			}
			
			int deliveryRowsInserted = 0;
			try {
				deliveryRowsInserted = saveSmsDeliveryStatus(robiDeliveryResponseStamped, robiSmsForDeliveryCheck);
				log.info("(" + primaryOperator + ") " + "Inserterd "+ deliveryRowsInserted +" rows in SMS Delivery Status Table");
			} catch (Exception e) {
				log.warn("(" + primaryOperator + ") " + "Failed to insert the Delivery Status rows.");
				e.printStackTrace();
				return;
			}
			
			int dlrUpdatedSms = smsDbService.updateHandsetDelivery(primaryOperator, robiSmsForDeliveryCheck);				
			if(dlrUpdatedSms == -1)
				log.info("(" + primaryOperator + ") " + "Failed to update the Handset Delivery Status after delivery check");
			else 
				log.info("(" + primaryOperator + ") " +  "Successful. "+ (System.currentTimeMillis() - startTime) + " ms elapsed for completing full cycle");				
			return;
			
			
		}
	}
	
	private int saveSmsDeliveryStatus(Map<Long, RobiDeliveryResponse> smsDeliveryResponse, List<SmsModel> sentSmsList) throws Exception{
		
		List<SmsDeliveryStatus> statusRows = new ArrayList<SmsDeliveryStatus>();
		List<Long> timestamp = new ArrayList<Long>(smsDeliveryResponse.keySet());
		Collections.sort(timestamp);
		int smsListPos = 0;
		for (Long timeKey : timestamp) {
			SmsDeliveryStatus singleStatus = new SmsDeliveryStatus();
			
			singleStatus.setCreateDate(Instant.ofEpochMilli(timeKey).atZone(ZoneId.systemDefault()).toLocalDateTime());			
			singleStatus.setStatusCode(smsDeliveryResponse.get(timeKey).getErrorCode());
			singleStatus.setStatusDescription(smsDeliveryResponse.get(timeKey).getStatus());
			singleStatus.setDeliveryStatus(smsDeliveryResponse.get(timeKey).getDescription());
			
			singleStatus.setSmsId(sentSmsList.get(smsListPos).getId());
			singleStatus.setMobileNo(sentSmsList.get(smsListPos).getMobileNo());
			
			statusRows.add(singleStatus);
			
			if(singleStatus.getStatusCode().equals("0")) {
				sentSmsList.get(smsListPos).setHandsetDelivery(singleStatus.getDeliveryStatus());
			}
			else {
				sentSmsList.get(smsListPos).setHandsetDelivery(singleStatus.getStatusCode());
			}
			
			smsListPos++;
		}
				
		int rowsInserted = -1;
		rowsInserted = deliveryStatusRepo.saveAll(statusRows).size();
		return rowsInserted;
	}
	
	private Map<Long, RobiDeliveryResponse> decodeRawResponse (Map<Long, String> rawResponseBody) throws JsonMappingException, JsonProcessingException{
		ObjectMapper deliveryStatusMapper = new ObjectMapper();
		Map<Long, RobiDeliveryResponse> smsDeliveryResponse = new HashMap<>();
		
		for (Map.Entry<Long, String> iterable_element : rawResponseBody.entrySet()) {
			smsDeliveryResponse.put(iterable_element.getKey(), deliveryStatusMapper.readValue(iterable_element.getValue(), RobiDeliveryResponse.class));
		}
		return smsDeliveryResponse;
	}
	
	private Map<Long, String>  callDeliveryApi(List<RobiDeliveryRequest> queryParams) throws Exception{

		RestTemplate restTemplate = new RestTemplate();
		HttpHeaders headers = new HttpHeaders();
		String deliveryUrl = baseUrl + "/sms/status";
		headers.setBearerAuth(robiToken.serveToken());

		ResponseEntity<String> checkDeliveryResponse = new ResponseEntity<>(HttpStatus.NO_CONTENT);
		Map<Long, String> responseStamped = new HashMap<>();

		String singleQuery = "";
		long startTime = System.currentTimeMillis();
		for (int i = 0; i < queryParams.size(); i++) {

			HttpEntity<String> httpRequest = new HttpEntity<>(headers);
			singleQuery = UriComponentsBuilder.fromUriString(deliveryUrl)
	        .queryParam("sender", queryParams.get(i).getSender())
	        .queryParam("messageId", queryParams.get(i).getMessageId())
	        .queryParam("receiver", (Object[]) queryParams.get(i).getReceiver()).toUriString();
			
			checkDeliveryResponse = restTemplate.exchange(singleQuery, HttpMethod.GET, httpRequest, String.class);
			if (checkDeliveryResponse.getStatusCodeValue() == 200) {
				responseStamped.put(System.currentTimeMillis(), checkDeliveryResponse.getBody());
			}else {
				log.warn("(" + primaryOperator + ") " + "Exception while calling check SMS delivery API with request URL: "
						+ singleQuery+ "the Response is: "+ checkDeliveryResponse.getBody());
			}
		}
		log.info("(" + primaryOperator + ") " + queryParams.size() + " Delivery API calling completed in " + (System.currentTimeMillis() - startTime) + " ms");
		return responseStamped;
	}
	
	private List<RobiDeliveryRequest> checkDeliveryRequestFormatter (List<SmsModel> smsSentByRobi) throws Exception{
		List<RobiDeliveryRequest> queryParam = new ArrayList<>();

		for (int i = 0; i<smsSentByRobi.size();i++) {
			String[] numberForRobi = new String[1];
			RobiDeliveryRequest rawDeliveryRequest = new RobiDeliveryRequest();

			rawDeliveryRequest.setSender(smsSender);
			rawDeliveryRequest.setMessageId(smsSentByRobi.get(i).getOperatorId());

			if (smsSentByRobi.get(i).getMobileNo().length() == 11) {
				numberForRobi[0] = "88" + smsSentByRobi.get(i).getMobileNo();
			} else {
				numberForRobi[0] = smsSentByRobi.get(i).getMobileNo();
			}
			rawDeliveryRequest.setReceiver(numberForRobi);
			queryParam.add(rawDeliveryRequest);
		}

		return queryParam;
		
	}
	
}
