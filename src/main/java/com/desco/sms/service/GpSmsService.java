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

import com.desco.sms.model.GpSmsRequest;
import com.desco.sms.model.GpSmsResponse;
import com.desco.sms.model.SmsModel;
import com.desco.sms.projection.GpSendSmsResponseField;
import com.desco.sms.projection.MobileOperatorCode;
import com.fasterxml.jackson.databind.ObjectMapper;


import lombok.extern.log4j.Log4j2;

@Service
@Log4j2
public class GpSmsService {
	@Value("${gp.operator.active}")
	private boolean isGpActive;
	@Value("${gp.sender}")
	private String smsSender;
	@Value("${gp.url}")
	private String baseUrl;
	@Value("${gp.user.name}")
	private String userName;
	@Value("${gp.user.password}")
	private String userPassword;
	@Value("${gp.additional.operator.active}")
	private boolean isAdditionalOperatorActive;
	@Value("${gp.additional.operators}")
	private String[] additionalOperators;
	@Value("${gp.api.group.limit}")
	private int groupSmsLimit;
	@Value("${gp.api.single.limit}")
	private int singleSmsLimit;
	@Value("${sms.fetch.multiplier.group}")
	private int fetchMultiplierGroup;
	@Value("${sms.fetch.multiplier.single}")
	private int fetchMultiplierSingle;

	@Autowired
	SmsDatabaseService smsDbService;

	static final String primaryOperator = MobileOperatorCode.GP.getShortName();
	ArrayList<String> longCodes = new ArrayList<>();
	ArrayList<String> shortCodes = new ArrayList<>();
	

	public void operateGp(String smsType) {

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
			
			Map<Long, GpSmsResponse> stampedGpResponse;
			try {
				stampedGpResponse = decodeSendSmsResponseJson(responseJson);
			} catch (Exception e) {
				log.warn("(" + primaryOperator + ") "+"["+sOrG+"] " + "Exception while decoding send SMS API response");
				 e.printStackTrace();					 
				 return;
			}
			
			List<SmsModel> sentSms = new ArrayList<SmsModel>();		
			if(smsType == "G") {
				List<List<SmsModel>> unsentPartitioned = createPartitionedSmsList(unsentSms);
				sentSms = prepareForSavingGroup(stampedGpResponse, unsentPartitioned);
			}else {
				sentSms = prepareForSavingSingle(stampedGpResponse, unsentSms);
			}
							
			int sentUpdatedSms = smsDbService.updateSentRelatedStatus(primaryOperator, sentSms);				
			if(sentUpdatedSms == -1)
				log.info("(" + primaryOperator + ") "+ "["+sOrG+"] " + "Failed to update the status of sent SMS");
			else 
				log.info("(" + primaryOperator + ")" + "["+sOrG+"] "+ "Successfull. "+ (System.currentTimeMillis() - startTime) + " ms elapsed for completing full cycle");
				
			return;
			
			} else {
				log.info("(" + primaryOperator + ") "+"["+sOrG+"] "+ " No SMS found for furhter processing");				
				return;
			}
			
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
	
	
	private List<SmsModel> prepareForSavingGroup (Map<Long, GpSmsResponse> parsedResponse, List<List<SmsModel>> groupedSmsList ) {
		List<Long> timestamp = new ArrayList<Long>(parsedResponse.keySet());
		Collections.sort(timestamp);
		int i=0;		
		for (Long timeKey : timestamp) {
//			System.out.println("sorted response map "+parsedResponse.get(timeKey));
			
			for (SmsModel partition : groupedSmsList.get(i)) {
				partition.setSentDate(Instant.ofEpochMilli(timeKey).atZone(ZoneId.systemDefault()).toLocalDateTime());
				partition.setOperatorId(parsedResponse.get(timeKey).getStatusInfo().get(GpSendSmsResponseField.serverReferenceCode));
				
				if(parsedResponse.get(timeKey).getStatusInfo().get(GpSendSmsResponseField.statusCode).equals("1000")) {
					partition.setSentStatus(parsedResponse.get(timeKey).getStatusInfo().get(GpSendSmsResponseField.errordescription));
					partition.setHandsetDelivery("DLR PENDING");
				}
				else {
					partition.setSentStatus(parsedResponse.get(timeKey).getStatusInfo().get(GpSendSmsResponseField.statusCode));
					partition.setHandsetDelivery(parsedResponse.get(timeKey).getStatusInfo().get(GpSendSmsResponseField.errordescription));
				}
			}
			i++;
		}
		return groupedSmsList.stream().flatMap(s -> s.stream()).collect(Collectors.toList());	
	}
	
	
	private List<SmsModel> prepareForSavingSingle (Map<Long, GpSmsResponse> parsedResponse, List<SmsModel> smsList ) {
		List<Long> timestamp = new ArrayList<Long>(parsedResponse.keySet());
		Collections.sort(timestamp);
		int i=0;
		for (Long timeKey : timestamp) {
			
			smsList.get(i).setSentDate(Instant.ofEpochMilli(timeKey).atZone(ZoneId.systemDefault()).toLocalDateTime());			
			smsList.get(i).setOperatorId(parsedResponse.get(timeKey).getStatusInfo().get(GpSendSmsResponseField.serverReferenceCode));

			if(parsedResponse.get(timeKey).getStatusInfo().get(GpSendSmsResponseField.statusCode).equals("1000")) {
				smsList.get(i).setSentStatus(parsedResponse.get(timeKey).getStatusInfo().get(GpSendSmsResponseField.errordescription));
				smsList.get(i).setHandsetDelivery("DLR PENDING");
			}
			else {
				smsList.get(i).setSentStatus(parsedResponse.get(timeKey).getStatusInfo().get(GpSendSmsResponseField.statusCode));
				smsList.get(i).setHandsetDelivery(parsedResponse.get(timeKey).getStatusInfo().get(GpSendSmsResponseField.errordescription));
			}
			i++;
		}
		
		return smsList;	
	}
	
	
 	private Map<Long, GpSmsResponse> decodeSendSmsResponseJson(Map<Long, String> responseJson) throws Exception{
		ObjectMapper smsResponseMapper = new ObjectMapper();
		Map<Long, GpSmsResponse> stampedResponseObject = new HashMap<>();
		for (Map.Entry<Long, String> singleResponseJson : responseJson.entrySet()) {
				stampedResponseObject.put(singleResponseJson.getKey(), 
						smsResponseMapper.readValue(singleResponseJson.getValue(), GpSmsResponse.class));			
		}
		return stampedResponseObject;		
	}
	
	private Map<Long, String> sendSms(List<String> smsJson) throws Exception{
		RestTemplate restTemplate = new RestTemplate();
		HttpHeaders headers = new HttpHeaders();
		headers.setContentType(MediaType.APPLICATION_JSON);
		String sendSmsUrl = baseUrl;
		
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

		List<String> jsonSmsBody = new ArrayList<String>();
		GpSmsRequest gpSms = new GpSmsRequest();
		
		ObjectMapper objectMapper = new ObjectMapper();

		gpSms.setFixedFields();
		gpSms.setUsername(userName);
		gpSms.setPassword(userPassword);
		gpSms.setCli(smsSender);

		if(smsType == "S") {
			gpSms.setApicode("1");
			gpSms.setTran_type("T");
			gpSms.setRequest_type("S");

			for (int i = 0; i < rawSmsBody.size(); i++) {
				String[] numberForGp = new String[1];
				gpSms.setMessagetype(rawSmsBody.get(i).getSmsLanguage().toString().equalsIgnoreCase("E") ?  "1": "3");
				gpSms.setMessage(rawSmsBody.get(i).getSmsText());
				gpSms.setClienttransid(rawSmsBody.get(i).getId().toString());
				if(rawSmsBody.get(i).getMobileNo().length() >= 13) {
					numberForGp[0] = rawSmsBody.get(i).getMobileNo().substring(rawSmsBody.get(i).getMobileNo().length()-11);
				} else {
					numberForGp[0] = rawSmsBody.get(i).getMobileNo();
				}
				gpSms.setMsisdn(numberForGp);
				
				jsonSmsBody.add(objectMapper.writeValueAsString(gpSms));
				
			}
		}

		else {
			gpSms.setApicode("5");
			gpSms.setTran_type("P");
			gpSms.setRequest_type("B");

			gpSms.setMessage(rawSmsBody.get(0).getSmsText());
			gpSms.setMessagetype(rawSmsBody.get(0).getSmsLanguage().toString().equalsIgnoreCase("E") ?  "1": "3");
			
			int partition = rawSmsBody.size()>groupSmsLimit ? rawSmsBody.size()/groupSmsLimit : 0;			
			int startIndex = 0;
			int endIndex = groupSmsLimit-1;
			
			for(int i=0;i<partition;i++) {							
				gpSms.setClienttransid(rawSmsBody.get(startIndex).getId().toString() + "-" + rawSmsBody.get(endIndex).getId().toString());
				
				ArrayList<String> numberForGp = new ArrayList<String>();
				for (int j = startIndex; j<= endIndex; j++) {				
					if(rawSmsBody.get(j).getMobileNo().length() >= 13) {
						numberForGp.add(rawSmsBody.get(j).getMobileNo().substring(rawSmsBody.get(j).getMobileNo().length()-11));
					} else {
						numberForGp.add(rawSmsBody.get(j).getMobileNo());
					}			
					
				}	
				
				String[] gpNumberArray = new String[ numberForGp.size() ];			
				gpSms.setMsisdn( numberForGp.toArray(gpNumberArray));
				
				jsonSmsBody.add(objectMapper.writeValueAsString(gpSms));
				
				startIndex = endIndex +1;
				endIndex += groupSmsLimit;				
			}
			
			endIndex = rawSmsBody.size()-1;			
			if(startIndex <= endIndex) {
				gpSms.setClienttransid(rawSmsBody.get(startIndex).getId().toString() + "-" + rawSmsBody.get(endIndex).getId().toString());
				
				ArrayList<String> numberForGp = new ArrayList<String>();
				for (int j = startIndex; j<= endIndex; j++) {				
					if(rawSmsBody.get(j).getMobileNo().length() >= 13) {
						numberForGp.add(rawSmsBody.get(j).getMobileNo().substring(rawSmsBody.get(j).getMobileNo().length()-11));
					} else {
						numberForGp.add(rawSmsBody.get(j).getMobileNo());
					}				
				}		
				String[] gpNumberArray = new String[ numberForGp.size() ];			
				gpSms.setMsisdn( numberForGp.toArray(gpNumberArray));

				jsonSmsBody.add(objectMapper.writeValueAsString(gpSms));
				
			}
		}
		return jsonSmsBody;

	}
	

	@PostConstruct
	public void generateNumberFormat(){
		if(isGpActive) {
			longCodes = MobileOperatorCode.GP.getLongCode();
			shortCodes = MobileOperatorCode.GP.getShortCode();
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
