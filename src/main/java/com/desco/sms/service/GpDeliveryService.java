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
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestTemplate;

import com.desco.sms.model.GpDeliveryRequest;
import com.desco.sms.model.GpDeliveryResponse;
import com.desco.sms.model.SmsDeliveryStatus;
import com.desco.sms.model.SmsModel;
import com.desco.sms.projection.GpCheckDeliveryResponseField;
import com.desco.sms.projection.MobileOperatorCode;
import com.desco.sms.repository.SmsDeliveryStatusRepository;
import com.desco.sms.repository.SmsRepository;
import com.fasterxml.jackson.databind.ObjectMapper;

import lombok.extern.log4j.Log4j2;

@Service
@Log4j2
public class GpDeliveryService {
	@Value("${gp.sender}")
	String smsSender;
	@Value("${gp.url}")
	String baseUrl;
	@Value("${gp.user.name}")
	String userName;
	@Value("${gp.user.password}")
	String userPassword;
	@Value("${gp.api.single.limit}")
	private int singleSmsLimit;
	@Value("${sms.fetch.multiplier.single}")
	private int fetchMultiplierSingle;

	@Autowired
	SmsRepository smsRepository;
	@Autowired
	SmsDeliveryStatusRepository deliveryStatusRepo;
	@Autowired
	SmsDatabaseService smsDbService;
	
	static final String primaryOperator = MobileOperatorCode.GP.getShortName();
		
	public void checkGpDelivery() {
		log.info("(" + primaryOperator + ") New Delivery Check cycle starting....");
		List<SmsModel> gpSmsForDeliveryCheck = new ArrayList<>();
		long startTime = System.currentTimeMillis();

		gpSmsForDeliveryCheck =  smsDbService.getSentSms(primaryOperator, singleSmsLimit*fetchMultiplierSingle);
		
		if(Objects.nonNull(gpSmsForDeliveryCheck) && gpSmsForDeliveryCheck.size()>0) {
			
			List<String> jsonFormattedRequest;
			try {
				 jsonFormattedRequest = checkDeliveryRequestFormatter(gpSmsForDeliveryCheck);
			} catch (Exception e) {
				 log.warn("(" + primaryOperator + ") " + "Exception while converting DLR Object to JSON");
				 e.printStackTrace();
				 return;
			}
			
			Map<Long, String> deliveryResponseStamped = new HashMap<>();
			try {
				 Long time = System.currentTimeMillis();
				deliveryResponseStamped = callDeliveryCheckApi(jsonFormattedRequest);
				log.info("(" + primaryOperator + ") " + jsonFormattedRequest.size()+" API call completed in "+(System.currentTimeMillis() - time)+"ms");
			} catch (Exception e) {
				log.warn("(" + primaryOperator + ") " + "Exception while calling check SMS delivery API with");
				e.printStackTrace();
				}
			
			Map<Long, GpDeliveryResponse> gpDeliveryResponseStamped = new HashMap<>();
			try {
				gpDeliveryResponseStamped = deliveryResponseDecoder(deliveryResponseStamped);
			} catch (Exception e) {
				log.warn("(" + primaryOperator + ") Exception while decoding DLR check API response");
				e.printStackTrace();
			}
			
			int deliveryRowsInserted = 0;
			try {
				deliveryRowsInserted = saveSmsDeliveryStatus(gpDeliveryResponseStamped, gpSmsForDeliveryCheck);
				log.info("(" + primaryOperator + ") " + "Inserterd "+ deliveryRowsInserted +" rows in SMS Delivery Status Table");
			} catch (Exception e) {
				log.warn("(" + primaryOperator + ") " + "Failed to insert the Delivery Status rows.");
				e.printStackTrace();
				return;
			}
			
			int dlrUpdatedSms = smsDbService.updateHandsetDelivery(primaryOperator, gpSmsForDeliveryCheck);				
			if(dlrUpdatedSms == -1)
				log.info("(" + primaryOperator + ") " + "Failed to update the Handset Delivery Status after delivery check");
			else 
				log.info("(" + primaryOperator + ") " +  "Successful. "+ (System.currentTimeMillis() - startTime) + " ms elapsed for completing full cycle");				
			return;
						
		} else {
			log.info("(" + primaryOperator + ") "+ " No DLR checking found.");				
			return;
		}
		
	}
	
	private int saveSmsDeliveryStatus(Map<Long, GpDeliveryResponse> smsDeliveryResponse, List<SmsModel> sentSmsList) throws Exception{
	
		List<SmsDeliveryStatus> statusRows = new ArrayList<SmsDeliveryStatus>();
		List<Long> timestamp = new ArrayList<Long>(smsDeliveryResponse.keySet());
		Collections.sort(timestamp);
		int smsListPos = 0;
		for (Long timeKey : timestamp) {
			SmsDeliveryStatus singleStatus = new SmsDeliveryStatus();
			
			singleStatus.setCreateDate(Instant.ofEpochMilli(timeKey).atZone(ZoneId.systemDefault()).toLocalDateTime());
			singleStatus.setStatusCode(smsDeliveryResponse.get(timeKey).getStatusInfo().get(GpCheckDeliveryResponseField.statusCode).toString());
			singleStatus.setStatusDescription(smsDeliveryResponse.get(timeKey).getStatusInfo().get(GpCheckDeliveryResponseField.errordescription).toString());
			
			if(singleStatus.getStatusCode().toString().equalsIgnoreCase("1000")) {
				int st = smsDeliveryResponse.get(timeKey).getStatusInfo().get(GpCheckDeliveryResponseField.deliverystatus).toString().indexOf("-") + 1;
				int end = smsDeliveryResponse.get(timeKey).getStatusInfo().get(GpCheckDeliveryResponseField.deliverystatus).toString().indexOf("]", st) ;
				singleStatus.setDeliveryStatus(smsDeliveryResponse.get(timeKey).getStatusInfo().get(GpCheckDeliveryResponseField.deliverystatus).toString().substring(st, end));
			}
			
			singleStatus.setSmsId(sentSmsList.get(smsListPos).getId());
			singleStatus.setMobileNo(sentSmsList.get(smsListPos).getMobileNo());
			
			statusRows.add(singleStatus);
			
			if(smsDeliveryResponse.get(timeKey).getStatusInfo().get(GpCheckDeliveryResponseField.statusCode).equals("1000")) {
				sentSmsList.get(smsListPos).setHandsetDelivery(singleStatus.getDeliveryStatus());
			}
			else {
				sentSmsList.get(smsListPos).setHandsetDelivery(smsDeliveryResponse.get(timeKey).getStatusInfo().get(GpCheckDeliveryResponseField.errordescription).toString());
			}
			
			smsListPos++;
		}
				
		int rowsInserted = -1;
		rowsInserted = deliveryStatusRepo.saveAll(statusRows).size();
		return rowsInserted;
	}
	
	private Map<Long, GpDeliveryResponse> deliveryResponseDecoder (Map<Long, String> checkDeliveryResponseJson) throws Exception {
		
		ObjectMapper deliveryStatusMapper = new ObjectMapper();
		Map<Long, GpDeliveryResponse> stampedResponseObject = new HashMap<>();
		
		for (Map.Entry<Long, String> singleResponseJson : checkDeliveryResponseJson.entrySet()) {
			stampedResponseObject.put(singleResponseJson.getKey(), 
					deliveryStatusMapper.readValue(singleResponseJson.getValue(), GpDeliveryResponse.class));			
		}
		return stampedResponseObject;
	}
	
	private Map<Long, String> callDeliveryCheckApi(List<String> deliveryRequestJson) throws Exception{
		RestTemplate restTemplate = new RestTemplate();
		HttpHeaders headers = new HttpHeaders();
		headers.setContentType(MediaType.APPLICATION_JSON);
		String deliveryUrl = baseUrl;
		
		String checkDeliveryResponseJson = "";
		Map<Long, String> responseStamped = new HashMap<>();
				
		for (int i = 0; i < deliveryRequestJson.size(); i++) {
			HttpEntity<String> httpRequest = new HttpEntity<>(deliveryRequestJson.get(i), headers);
			checkDeliveryResponseJson = restTemplate.postForObject(deliveryUrl, httpRequest, String.class);			
			responseStamped.put(System.currentTimeMillis(), checkDeliveryResponseJson);
		}
		return responseStamped;
	}

	
	private List<String> checkDeliveryRequestFormatter (List<SmsModel> smsSentByGp) throws Exception{

		GpDeliveryRequest rawDeliveryRequest = new GpDeliveryRequest();
		List<String> jsonDeliReqBody = new ArrayList<>();
		ObjectMapper objectMapper = new ObjectMapper();

		rawDeliveryRequest.setFixedFields(userName, userPassword, smsSender);
		String[] numberForGp = new String[1];
		for (SmsModel sms : smsSentByGp) {
			rawDeliveryRequest.setOperatortransid(sms.getOperatorId());
			if(sms.getMobileNo().length() >= 13) {
				numberForGp[0] = sms.getMobileNo().substring(sms.getMobileNo().length() - 11);
			} else {
				numberForGp[0] = sms.getMobileNo();
			}
			rawDeliveryRequest.setMsisdn(numberForGp);
			rawDeliveryRequest.setClienttransid(sms.getId().toString());

			jsonDeliReqBody.add(objectMapper.writeValueAsString(rawDeliveryRequest));
		}
		return jsonDeliReqBody;
	}

}
