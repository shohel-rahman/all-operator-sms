package com.desco.sms.service;

import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.Iterator;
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

import com.desco.sms.model.BlDeliveryRequest;
import com.desco.sms.model.BlDeliveryResponse;
import com.desco.sms.model.SmsDeliveryStatus;
import com.desco.sms.model.SmsModel;
import com.desco.sms.projection.BlCheckDeliveryResponseField;
import com.desco.sms.projection.MobileOperatorCode;
import com.desco.sms.repository.SmsDeliveryStatusRepository;
import com.desco.sms.repository.SmsRepository;
import com.fasterxml.jackson.databind.ObjectMapper;

import lombok.extern.log4j.Log4j2;

@Service
@Log4j2
public class BlDeliveryService {
	@Value("${banglalink.sender}")
	String smsSender;
	@Value("${banglalink.url}")
	String baseUrl;
	@Value("${banglalink.user.name}")
	String userName;
	@Value("${banglalink.user.password}")
	String userPassword;
	@Value("${banglalink.api.single.limit}")
	private int singleSmsLimit;
	@Value("${sms.fetch.multiplier.single}")
	private int fetchMultiplierSingle;

	@Autowired
	SmsRepository smsRepository;
	@Autowired
	SmsDeliveryStatusRepository deliveryStatusRepo;
	@Autowired
	SmsDatabaseService smsDbService;
	
	static final String primaryOperator = MobileOperatorCode.BANGLALINK.getShortName();
		
	public void checkBlDelivery() {
		log.info("(" + primaryOperator + ") New Delivery Check cycle starting....");
		List<SmsModel> blSmsForDeliveryCheck = new ArrayList<>();
		long startTime = System.currentTimeMillis();

		blSmsForDeliveryCheck =  smsDbService.getSentSms(primaryOperator, singleSmsLimit*fetchMultiplierSingle);
		
		if(Objects.nonNull(blSmsForDeliveryCheck) && blSmsForDeliveryCheck.size()>0) {
			
			List<String> jsonFormattedRequest;
			try {
				 jsonFormattedRequest = checkDeliveryRequestFormatter(blSmsForDeliveryCheck);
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
			
			Map<Long, BlDeliveryResponse> BlDeliveryResponseStamped = new HashMap<>();
			try {
				BlDeliveryResponseStamped = deliveryResponseDecoder(deliveryResponseStamped);
			} catch (Exception e) {
				log.warn("(" + primaryOperator + ") Exception while decoding DLR check API response");
				e.printStackTrace();
			}
			
			int deliveryRowsInserted = 0;
			try {
				deliveryRowsInserted = saveSmsDeliveryStatus(BlDeliveryResponseStamped, blSmsForDeliveryCheck);
				log.info("(" + primaryOperator + ") " + "Inserterd "+ deliveryRowsInserted +" rows in SMS Delivery Status Table");
			} catch (Exception e) {
				log.warn("(" + primaryOperator + ") " + "Failed to insert the Delivery Status rows.");
				e.printStackTrace();
				return;
			}
			
			int dlrUpdatedSms = smsDbService.updateHandsetDelivery(primaryOperator, blSmsForDeliveryCheck);				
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
	
	private int saveSmsDeliveryStatus(Map<Long, BlDeliveryResponse> smsDeliveryResponse, List<SmsModel> sentSmsList) throws Exception{
	
		List<SmsDeliveryStatus> statusRows = new ArrayList<SmsDeliveryStatus>();
		List<Long> timestamp = new ArrayList<Long>(smsDeliveryResponse.keySet());
		Collections.sort(timestamp);
		int smsListPos = 0;
		for (Long timeKey : timestamp) {
			SmsDeliveryStatus singleStatus = new SmsDeliveryStatus();
			
			singleStatus.setCreateDate(Instant.ofEpochMilli(timeKey).atZone(ZoneId.systemDefault()).toLocalDateTime());
			singleStatus.setStatusCode(smsDeliveryResponse.get(timeKey).getStatusInfo().get(BlCheckDeliveryResponseField.statusCode).toString());
			singleStatus.setStatusDescription(smsDeliveryResponse.get(timeKey).getStatusInfo().get(BlCheckDeliveryResponseField.errordescription).toString());
			
			if(singleStatus.getStatusCode().toString().equalsIgnoreCase("1000")) {
				
				String dlrStatusArr = smsDeliveryResponse.get(timeKey).getStatusInfo().get(BlCheckDeliveryResponseField.deliverystatus).toString();
				dlrStatusArr = dlrStatusArr.substring(1, dlrStatusArr.length()-1);				
				
				if(dlrStatusArr.contains(",")) {
					
					String[] fullDlrStatus = dlrStatusArr.split(",");					
					String overallStatus = "";
					for (int i=0; i<fullDlrStatus.length; i++) {
						String [] hy = fullDlrStatus[i].split("-");						
						overallStatus = hy[1];
						if(!hy[1].equalsIgnoreCase("Delivered")) {							
							break;
						}
					}

					singleStatus.setDeliveryStatus(overallStatus);
				}
				else {
					int st = smsDeliveryResponse.get(timeKey).getStatusInfo().get(BlCheckDeliveryResponseField.deliverystatus).toString().indexOf("-");
					singleStatus.setDeliveryStatus(dlrStatusArr.substring(st, dlrStatusArr.length()));
				}
			}
			
			singleStatus.setSmsId(sentSmsList.get(smsListPos).getId());
			singleStatus.setMobileNo(sentSmsList.get(smsListPos).getMobileNo());
			
			statusRows.add(singleStatus);
			
			if(smsDeliveryResponse.get(timeKey).getStatusInfo().get(BlCheckDeliveryResponseField.statusCode).equals("1000")) {
				sentSmsList.get(smsListPos).setHandsetDelivery(singleStatus.getDeliveryStatus());
			}
			else {
				sentSmsList.get(smsListPos).setHandsetDelivery(smsDeliveryResponse.get(timeKey).getStatusInfo().get(BlCheckDeliveryResponseField.errordescription).toString());
			}
			
			smsListPos++;
		}
				
		int rowsInserted = -1;
		rowsInserted = deliveryStatusRepo.saveAll(statusRows).size();
		return rowsInserted;
	}
	
	private Map<Long, BlDeliveryResponse> deliveryResponseDecoder (Map<Long, String> checkDeliveryResponseJson) throws Exception {
		
		ObjectMapper deliveryStatusMapper = new ObjectMapper();
		Map<Long, BlDeliveryResponse>stampedResponseObject =new HashMap<>();
		
		for (Map.Entry<Long, String> singleResponseJson : checkDeliveryResponseJson.entrySet()) {
			stampedResponseObject.put(singleResponseJson.getKey(), 
					deliveryStatusMapper.readValue(singleResponseJson.getValue(), BlDeliveryResponse.class));			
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

	
	private List<String> checkDeliveryRequestFormatter (List<SmsModel> smsSentByBl) throws Exception{

		BlDeliveryRequest rawDeliveryRequest = new BlDeliveryRequest();
		List<String> jsonDeliReqBody = new ArrayList<>();
		ObjectMapper objectMapper = new ObjectMapper();

		rawDeliveryRequest.setFixedFields(userName, userPassword, smsSender);
		String[] numberForBl = new String[1];
		for (SmsModel sms : smsSentByBl) {
			rawDeliveryRequest.setOperatortransid(sms.getOperatorId());
			if(sms.getMobileNo().length() >= 13) {
				numberForBl[0] = sms.getMobileNo().substring(sms.getMobileNo().length() - 11);
			} else {
				numberForBl[0] = sms.getMobileNo();
			}
			rawDeliveryRequest.setMsisdn(numberForBl);
			rawDeliveryRequest.setClienttransid(sms.getId().toString());

			jsonDeliReqBody.add(objectMapper.writeValueAsString(rawDeliveryRequest));
		}
		return jsonDeliReqBody;
	}

}
