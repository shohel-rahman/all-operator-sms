package com.desco.sms.service;

import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

import javax.annotation.PostConstruct;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestTemplate;

import com.desco.sms.model.RobiSendSmsRequest;
import com.desco.sms.model.RobiSmsResponse;
import com.desco.sms.model.SmsModel;
import com.desco.sms.projection.MobileOperatorCode;
import com.fasterxml.jackson.databind.ObjectMapper;

import lombok.extern.log4j.Log4j2;

@Service
@Log4j2
public class RobiSmsService {
	@Value("${robi.operator.active}")
	private boolean isRobiActive;
	@Value("${robi.additional.operator.active}")
	private boolean isAdditionalOperatorActive;
	@Value("${robi.additional.operators}")
	private String[] additionalOperators;
	@Value("${robi.sender}")
	String smsSender;
	@Value("${robi.url}")
	private String baseUrl;
	@Value("${robi.api.group.limit}")
	private int groupSmsLimit;
	@Value("${robi.api.single.limit}")
	private int singleSmsLimit;
	@Value("${sms.fetch.multiplier.group}")
	private int fetchMultiplierGroup;
	@Value("${sms.fetch.multiplier.single}")
	private int fetchMultiplierSingle;
	
	@Autowired
	SmsDatabaseService smsDbService;
	@Autowired
	RobiTokenService robiToken = new RobiTokenService();

	static final String primaryOperator = MobileOperatorCode.ROBI.getShortName();
	ArrayList<String> longCodes = new ArrayList<>();
	ArrayList<String> shortCodes = new ArrayList<>();
	
	public void operateRobi(String smsType) {
		
		long startTime = 0;
		String sOrG = smsType == "S" ? "SINGLE":"GROUP";
					
		log.info("(" + primaryOperator + ") "+"["+sOrG+"] " +  " New cycle is starting");
		
		startTime = System.currentTimeMillis();
		List<SmsModel> unsentSms;
		if(smsType == "G") {
			unsentSms = smsDbService.getGroupSms(primaryOperator, longCodes, shortCodes, groupSmsLimit*fetchMultiplierGroup);
		}
		else if(smsType == "S") {
			unsentSms = smsDbService.getSingleSms(primaryOperator, longCodes, shortCodes, singleSmsLimit*fetchMultiplierSingle);
		}
		else {
			log.info("(" + primaryOperator + ")"+ "["+sOrG+"] "+ "Invalid SMS Type.");
			return;					
		}
		
		if(Objects.nonNull(unsentSms) && unsentSms.size()>0) {
			List<String> smsSendRequestJson;
			try {
				smsSendRequestJson = sendSmsRequestFormatter(unsentSms, smsType);
				log.info("(" + primaryOperator + ") "+ "["+sOrG+"] " + "SMS are converted to JSON object");
			} catch (Exception e) {
				log.warn("(" + primaryOperator + ") " + "["+sOrG+"] "+ "Exception while converting sms Object to JSON");
				e.printStackTrace();					
				return;
			}
//			System.out.println("Request JSON string "+smsSendRequestJson);
			
			Map<Long, String> responseJson;
			try {
				Long time = System.currentTimeMillis();
				responseJson = sendSms(smsSendRequestJson);
				log.info("(" + primaryOperator + ") "+ "["+sOrG+"] " + smsSendRequestJson.size()+" API call completed in "+(System.currentTimeMillis() - time)+"ms");
			} catch (Exception e) {
				log.warn("(" + primaryOperator + ") " +"["+sOrG+"] "+ "Exception while calling send SMS API");
				e.printStackTrace();					
				return;
			}
//			System.out.println("Response Map "+responseJson);
			
			Map<Long, RobiSmsResponse> stampedRobiResponse;
			try {
				stampedRobiResponse = decodeSendSmsResponseJson(responseJson);
			} catch (Exception e) {
				log.warn("(" + primaryOperator + ") "+"["+sOrG+"] " + "Exception while decoding send SMS API response");
				 e.printStackTrace();					 
				 return;
			}
//			System.out.println("Unsorted Response "+stampedRobiResponse);
			
			List<SmsModel> sentSms = new ArrayList<SmsModel>();		
			if(smsType == "G") {
				List<List<SmsModel>> unsentPartitioned = createPartitionedSmsList(unsentSms);
				sentSms = prepareForSavingGroup(stampedRobiResponse, unsentPartitioned);
			}else {
				sentSms = prepareForSavingSingle(stampedRobiResponse, unsentSms);
			}
			
			int sentUpdatedSms = smsDbService.updateSentRelatedStatus(primaryOperator, sentSms);				
			if(sentUpdatedSms == -1)
				log.info("(" + primaryOperator + ") "+ "["+sOrG+"] " + "Failed to update the status of sent SMS");
			else 
				log.info("(" + primaryOperator + ")" + "["+sOrG+"] "+ "Successfull. "+ (System.currentTimeMillis() - startTime) + " ms elapsed for completing full cycle");
				
			return;
			
			
		}else {
			log.info("(" + primaryOperator + ") "+"["+sOrG+"] "+ " No SMS found for furhter processing");				
			return;
		}
	}
	
	
	private List<SmsModel> prepareForSavingSingle (Map<Long, RobiSmsResponse> parsedResponse, List<SmsModel> smsList ) {
		List<Long> timestamp = new ArrayList<Long>(parsedResponse.keySet());
		Collections.sort(timestamp);
		int i=0;
		for (Long timeKey : timestamp) {
//			System.out.println("sorted response map "+parsedResponse.get(timeKey));
			smsList.get(i).setSentDate(Instant.ofEpochMilli(timeKey).atZone(ZoneId.systemDefault()).toLocalDateTime());			
			smsList.get(i).setOperatorId(parsedResponse.get(timeKey).getMessageId());

			if(parsedResponse.get(timeKey).getStatus().equals("SUCCESS")) {
				smsList.get(i).setSentStatus(parsedResponse.get(timeKey).getStatus());
				smsList.get(i).setHandsetDelivery("DLR PENDING");
			}
			else {
				smsList.get(i).setSentStatus(parsedResponse.get(timeKey).getErrorCode());
				smsList.get(i).setHandsetDelivery(parsedResponse.get(timeKey).getDescription());
			}
			i++;
		}
		
		return smsList;	
	}
	
	private List<SmsModel> prepareForSavingGroup (Map<Long, RobiSmsResponse> parsedResponse, List<List<SmsModel>> groupedSmsList ) {
		List<Long> timestamp = new ArrayList<Long>(parsedResponse.keySet());
		Collections.sort(timestamp);
		int i=0;		
		for (Long timeKey : timestamp) {
//			System.out.println("sorted response map "+parsedResponse.get(timeKey));
			
			for (SmsModel partition : groupedSmsList.get(i)) {
				partition.setSentDate(Instant.ofEpochMilli(timeKey).atZone(ZoneId.systemDefault()).toLocalDateTime());
				partition.setOperatorId(parsedResponse.get(timeKey).getMessageId());
				
				if(parsedResponse.get(timeKey).getStatus().equals("SUCCESS")) {
					partition.setSentStatus(parsedResponse.get(timeKey).getStatus());
					partition.setHandsetDelivery("DLR PENDING");
				}
				else {
					partition.setSentStatus(parsedResponse.get(timeKey).getErrorCode());
					partition.setHandsetDelivery(parsedResponse.get(timeKey).getDescription());
				}
			}
			i++;
		}
		return groupedSmsList.stream().flatMap(s -> s.stream()).collect(Collectors.toList());
	}
	

	private List<List<SmsModel>> createPartitionedSmsList (List<SmsModel> nonPartitionedSms) {
		
		int partition = nonPartitionedSms.size()>groupSmsLimit ? nonPartitionedSms.size()/groupSmsLimit : 0;			
		int startIndex = 0;
		int endIndex = groupSmsLimit-1;
		
		List<List<SmsModel>> partitionedSms = new ArrayList<List<SmsModel>>();
		
		for(int i=0;i<partition;i++) {				
			partitionedSms.add(nonPartitionedSms.subList(startIndex, endIndex+1));			
			startIndex = endIndex +1;
			endIndex += groupSmsLimit;				
		}		
		
		endIndex = nonPartitionedSms.size()-1;			
		if(startIndex <= endIndex) {
			partitionedSms.add(nonPartitionedSms.subList(startIndex, endIndex+1));
		}		
		
		return partitionedSms;
	}
	
	
	private Map<Long, RobiSmsResponse> decodeSendSmsResponseJson(Map<Long, String> responseJson) throws Exception{
		ObjectMapper smsResponseMapper = new ObjectMapper();
		Map<Long, RobiSmsResponse> stampedResponseObject = new HashMap<>();
		for (Map.Entry<Long, String> singleResponseJson : responseJson.entrySet()) {
				stampedResponseObject.put(singleResponseJson.getKey(), 
						smsResponseMapper.readValue(singleResponseJson.getValue(), RobiSmsResponse.class));			
		}
		return stampedResponseObject;		
	}
	
	
	private Map<Long, String> sendSms(List<String> smsJson) throws Exception{
		RestTemplate restTemplate = new RestTemplate();
		HttpHeaders headers = new HttpHeaders();
		headers.setContentType(MediaType.APPLICATION_JSON);
		
		//Token service a try catch gula modify kora lagbe
		headers.setBearerAuth(robiToken.serveToken());
		
		String sendSmsUrl = baseUrl + "/sms/send";
		
		String sendSmsResponseJson;
		Map<Long, String> responseJsonStamped = new HashMap<>(); 
		
		for (int i = 0; i < smsJson.size(); i++) {
		
			HttpEntity<String> httpRequest = new HttpEntity<>(smsJson.get(i), headers);
			sendSmsResponseJson = restTemplate.postForObject(sendSmsUrl, httpRequest, String.class);
			responseJsonStamped.put(System.currentTimeMillis(), sendSmsResponseJson);
		}
		return responseJsonStamped;
	}
	
	private List<String> sendSmsRequestFormatter(List<SmsModel> rawSmsBody, String smsType) throws Exception{
		List<String> jsonSmsBody = new ArrayList<>();
		RobiSendSmsRequest robiSms = new RobiSendSmsRequest();		
		ObjectMapper objectMapper = new ObjectMapper();

		robiSms.setSender(smsSender);
		
		if(smsType == "S") {
			String[] numberForRobi = new String[1];
			robiSms.setMsgType("T");
			robiSms.setRequestType("S");
			
			for (int i = 0; i < rawSmsBody.size(); i++) {
				
				robiSms.setContent(rawSmsBody.get(i).getSmsText());
				robiSms.setContentType(rawSmsBody.get(i).getSmsLanguage().toString().equalsIgnoreCase("E") ?  "1": "2");
				
				if (rawSmsBody.get(i).getMobileNo().length() == 11) {
					numberForRobi[0] = "88" + rawSmsBody.get(i).getMobileNo();
				} else {
					numberForRobi[0] = rawSmsBody.get(i).getMobileNo();
				}
				robiSms.setReceiver(numberForRobi);

				jsonSmsBody.add(objectMapper.writeValueAsString(robiSms));
				
			}			
		}else {			
			robiSms.setMsgType("P");
			robiSms.setRequestType("B");
			robiSms.setContentType("2");
			
			robiSms.setContent(rawSmsBody.get(0).getSmsText());		
			
			int partition = rawSmsBody.size()>groupSmsLimit ? rawSmsBody.size()/groupSmsLimit : 0;			
			int startIndex = 0;
			int endIndex = groupSmsLimit-1;
			
			for(int i=0;i<partition;i++) {				
				
				ArrayList<String> numberForRobi = new ArrayList<String>();
				for (int j = startIndex; j<= endIndex; j++) {	
					if (rawSmsBody.get(j).getMobileNo().length() == 11) {
						numberForRobi.add("88" + rawSmsBody.get(j).getMobileNo());
					} else {
						numberForRobi.add(rawSmsBody.get(j).getMobileNo());
					}			
				}	
//				System.out.println("lIST "+numberForRobi);
				
				String[] robiNumberArray = new String[ numberForRobi.size() ];
				numberForRobi.toArray(robiNumberArray);
//				System.out.println("array "+robiNumberArray);
				robiSms.setReceiver(robiNumberArray);
				
				jsonSmsBody.add(objectMapper.writeValueAsString(robiSms));
				
				startIndex = endIndex +1;
				endIndex += groupSmsLimit;				
			}
			
			endIndex = rawSmsBody.size()-1;			
			if(startIndex <= endIndex) {
				
				ArrayList<String> numberForRobi = new ArrayList<String>();
				for (int j = startIndex; j<= endIndex; j++) {	
					if (rawSmsBody.get(j).getMobileNo().length() == 11) {
						numberForRobi.add("88" + rawSmsBody.get(j).getMobileNo());
					} else {
						numberForRobi.add(rawSmsBody.get(j).getMobileNo());
					}			
				}	
				
				String[] robiNumberArray = new String[ numberForRobi.size() ];			
				robiSms.setReceiver( numberForRobi.toArray(robiNumberArray));
				
				jsonSmsBody.add(objectMapper.writeValueAsString(robiSms));
			}
		}
		
		return jsonSmsBody;
	}

	@PostConstruct
	public void generateNumberFormat(){
		if(isRobiActive) {
			longCodes = MobileOperatorCode.ROBI.getLongCode();
			shortCodes = MobileOperatorCode.ROBI.getShortCode();
			if (isAdditionalOperatorActive) {
				additionalOperatorChecker();
			}
		}
	}

	private void additionalOperatorChecker() {
		log.info("(" + primaryOperator + ") " + "Additional operator is active ");
		log.info("Additional operators are: ");
		for (String operator : additionalOperators) {
			log.info(operator);
			longCodes.addAll(MobileOperatorCode.match(operator).getLongCode());
			shortCodes.addAll(MobileOperatorCode.match(operator).getShortCode());
		}
		
	}

}
