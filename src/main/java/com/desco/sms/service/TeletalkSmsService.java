package com.desco.sms.service;

import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Queue;
import java.util.Set;

import javax.annotation.PostConstruct;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestTemplate;

import com.desco.sms.model.SmsModel;
import com.desco.sms.model.TeleBulkResponseModel;
import com.desco.sms.projection.MobileOperatorCode;
import com.desco.sms.projection.TeleSendSmsRequest;
import com.desco.sms.repository.TeleBulkResponseRepository;
import com.fasterxml.jackson.databind.ObjectMapper;

import lombok.extern.log4j.Log4j2;

@Service
@Log4j2
public class TeletalkSmsService {
	@Value("${teletalk.url}")
	String baseUrl;
	@Value("${teletalk.user.name}")
	String userName;
	@Value("${teletalk.user.password}")
	String userPassword;
	@Value("${teletalk.max.chunk.size}")
	int maxChunkSize;
	@Value("${teletalk.additional.operator.active}")
	private boolean isAdditionalOperatorActive;
	@Value("${teletalk.additional.operators}")
	private String[] additionalOperators;
	@Value("${teletalk.group.limit}")
	private int groupSmsLimit;
	@Value("${teletalk.fetch.multiplier}")
	private int fetchMultiplier;
	
	@Autowired
	SmsDatabaseService smsDbService;
	@Autowired
	TeleBulkResponseRepository teleBulkResponseRepository;

	static final String primaryOperator = MobileOperatorCode.TELETALK.getShortName();
	ArrayList<String> longCodes = new ArrayList<>();
	ArrayList<String> shortCodes = new ArrayList<>();
	
	public void operateTeletalk(String smsType) {

		long startTime = 0;
		String sOrG = smsType == "S" ? "SINGLE":"GROUP";
					
		log.info("(" + primaryOperator + ") "+"["+sOrG+"] " +  " New cycle is starting");
		
		startTime = System.currentTimeMillis();
		List<SmsModel> unsentSms;
		if(smsType == "G") {
			unsentSms = smsDbService.getGroupSms(primaryOperator, longCodes, shortCodes, groupSmsLimit*fetchMultiplier);
		}
		else if(smsType == "S") {
			unsentSms = smsDbService.getSingleSms(primaryOperator, longCodes, shortCodes, maxChunkSize*fetchMultiplier);
		}
		else {
			log.info("(" + primaryOperator + ")"+ "["+sOrG+"] "+ "Invalid SMS Type.");
			return;
					
		}
		
		if(Objects.nonNull(unsentSms) && unsentSms.size()>0) {
			List<SmsModel> originalSmsList = new ArrayList<SmsModel>();
			for (SmsModel sms : unsentSms) {
				originalSmsList.add(sms);
			}

			List<String> smsSendRequestJson;
			try {
				smsSendRequestJson = sendSmsRequestFormatter(unsentSms, smsType);
				log.info("(" + primaryOperator + ") "+ "["+sOrG+"] " + "SMS are converted to JSON object");
			} catch (Exception e) {
				log.warn("(" + primaryOperator + ") " + "["+sOrG+"] "+ "Exception while converting sms Object to JSON");
				e.printStackTrace();					
				return;
			}
//			System.out.println(smsSendRequestJson);
			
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
			
			Map<Long, TeleBulkResponseModel> stampedTeletalkResponse;
			try {
				stampedTeletalkResponse = decodeSendSmsResponseJson(responseJson);
			} catch (Exception e) {
				log.warn("(" + primaryOperator + ") "+"["+sOrG+"] " + "Exception while decoding send SMS API response");
				 e.printStackTrace();					 
				 return;
			}
//			System.out.println(stampedTeletalkResponse);
						
			List<SmsModel> sentSms = new ArrayList<SmsModel>();		
			sentSms = prepareForSavingSorted(stampedTeletalkResponse, originalSmsList);			
			int rowsInserted;
			try {
				rowsInserted = saveTeletalkBulkResponse(stampedTeletalkResponse);
				log.info("(" + primaryOperator + ") "+ "["+sOrG+"] " + "Inserterd "+ rowsInserted +" rows in Teletalk Bulk Response Table");
			}catch (Exception e) {
				log.warn("(" + primaryOperator + ") "+"["+sOrG+"] " + "Exception while inserting rows in Teletalk Bulk Response Table");
				e.printStackTrace();
				return;
			}
										
			int sentUpdatedSms = smsDbService.updateSentRelatedStatus(primaryOperator, sentSms);				
			if(sentUpdatedSms == -1)
				log.info("(" + primaryOperator + ") "+ "["+sOrG+"] " + "Failed to update the status of sent SMS");
			else 
				log.info("(" + primaryOperator + ") " + "["+sOrG+"] "+ "Successful. "+ (System.currentTimeMillis() - startTime) + " ms elapsed for completing full cycle");				
			return;
			
			} else {
				log.info("(" + primaryOperator + ") "+"["+sOrG+"] "+ " No SMS found for furhter processing");				
				return;
			}
			
	}
	
	
	private int saveTeletalkBulkResponse (Map<Long, TeleBulkResponseModel> receivedTeletalkResponse) throws Exception{
		
		List<TeleBulkResponseModel> rowsToInsert = new ArrayList<>(receivedTeletalkResponse.values());
		int i=0;
		for (Map.Entry<Long, TeleBulkResponseModel> receivedResponse : receivedTeletalkResponse.entrySet()) {				
			rowsToInsert.get(i).setDetails(trimResponseDetail(receivedResponse.getValue().getDetails()));
			rowsToInsert.get(i).setProcessing_details(trimResponseDetail(receivedResponse.getValue().getProcessing_details()));			
			rowsToInsert.get(i).setCreate_date(Instant.ofEpochMilli(receivedResponse.getKey()).atZone(ZoneId.systemDefault()).toLocalDateTime());
			i++;
		}	

		int rowCount = teleBulkResponseRepository.saveAll(rowsToInsert).size();
		return rowCount;
	}
	

	private List<SmsModel> prepareForSavingSorted (Map<Long, TeleBulkResponseModel> parsedResponse, List<SmsModel> smsList ){
		List<Long> timestamp = new ArrayList<Long>(parsedResponse.keySet());
		Collections.sort(timestamp);
		int listPosition = 0;
		for (Long timeKey : timestamp) {
			int start = parsedResponse.get(timeKey).getProcessing_details().indexOf("=");
			int end = parsedResponse.get(timeKey).getProcessing_details().indexOf("|", start);
			int noOfSms = Integer.parseInt(parsedResponse.get(timeKey).getProcessing_details().substring(start + 1, end));
//			System.out.println("response = "+parsedResponse.get(timeKey)+" SMS holo "+noOfSms);
			
			//Extracting the individual SMS sent status from response body
			Queue<String> individualSentStatus = teleResponseProcessingDetailsFieldDecoder(parsedResponse.get(timeKey).getProcessing_details());
//			System.out.println(individualSentStatus);
			// Extracting the individual identifier for sent SMS from response body
			Queue<String> individualOperatorId = teleResponseDetailsFieldDecoder(parsedResponse.get(timeKey).getDetails());
//			System.out.println(individualOperatorId);	
			
			for(int j=listPosition; j<noOfSms+listPosition; j++) {
				
//				System.out.println("J= "+j+" SMS id is "+smsList.get(j).getId());
				smsList.get(j).setSentDate(Instant.ofEpochMilli(timeKey).atZone(ZoneId.systemDefault()).toLocalDateTime());	
				smsList.get(j).setSentStatus("Y");
				
				if (individualSentStatus.peek().equals("RS")) {
					smsList.get(j).setOperatorId(individualOperatorId.poll());
				}
				
				smsList.get(j).setHandsetDelivery(individualSentStatus.poll());
			}
			listPosition += noOfSms;
		}
		return smsList;
	}
	private List<SmsModel> prepareForSaving (Map<Long, TeleBulkResponseModel> parsedResponse, List<SmsModel> smsList ) {
//		System.out.println("lsit er size = "+smsList.size());
		Set<Long> timestamp = parsedResponse.keySet();
		Collection<TeleBulkResponseModel> sendResponses = parsedResponse.values();
		
		ArrayList<Long> timeList = new ArrayList<Long>(timestamp);
		ArrayList<TeleBulkResponseModel> sendResponseList = new ArrayList<TeleBulkResponseModel>(sendResponses);
		
		int listPosition = 0;
		for(int i=0; i<sendResponseList.size(); i++) {			
			int start = sendResponseList.get(i).getProcessing_details().indexOf("=");
			int end = sendResponseList.get(i).getProcessing_details().indexOf("|", start);
			int noOfSms = Integer.parseInt(sendResponseList.get(i).getProcessing_details().substring(start + 1, end));
//			System.out.println("response no(I)= "+i+" SMS holo "+noOfSms);			
			
			//Extracting the individual SMS sent status from response body
			Queue<String> individualSentStatus = teleResponseProcessingDetailsFieldDecoder(sendResponseList.get(i).getProcessing_details());
//			System.out.println(individualSentStatus);
			// Extracting the individual identifier for sent SMS from response body
			Queue<String> individualOperatorId = teleResponseDetailsFieldDecoder(sendResponseList.get(i).getDetails());
//			System.out.println(individualOperatorId);			
			for(int j=listPosition; j<noOfSms+listPosition; j++) {
				
//				System.out.println("J= "+j+" SMS id is "+smsList.get(j).getId());
				smsList.get(j).setSentDate(Instant.ofEpochMilli(timeList.get(i)).atZone(ZoneId.systemDefault()).toLocalDateTime());	
				smsList.get(j).setSentStatus("Y");
				
				if (individualSentStatus.peek().equals("RS")) {
					smsList.get(j).setOperatorId(individualOperatorId.poll());
				}
				
				smsList.get(j).setHandsetDelivery(individualSentStatus.poll());
			}
			listPosition += noOfSms;
		}
		
		return smsList;
		
	}

	
	private String trimResponseDetail(String large) {
		return large.substring(0, large.indexOf("|"));
	}

	private Queue<String> teleResponseDetailsFieldDecoder(String line) {
		Queue<String> individualResponseId = new LinkedList<>();
		int start = line.indexOf("=");
		int end = line.indexOf("|", start);
		int noOfRecords = 0;
		if (start > 0 && end > start) {
			noOfRecords = Integer.parseInt(line.substring(start + 1, end));
			for (int i = 0; i < noOfRecords; i++) {
				start = line.indexOf("ID=", end) + 3;
				end = line.indexOf(",", start);
				individualResponseId.add(line.substring(start, end));
			}
		}
		return individualResponseId;
	}

	private Queue<String> teleResponseProcessingDetailsFieldDecoder(String line) {
		Queue<String> individualResponseCode = new LinkedList<>();
		int start = line.indexOf("=");
		int end = line.indexOf("|", start);
		int noOfRecords = 0;
		if (start > 0 && end > start) {
			noOfRecords = Integer.parseInt(line.substring(start + 1, end));
			for (int i = 1; i < noOfRecords; i++) {
				start = end;
				end = line.indexOf("|", start + 1);
				individualResponseCode.add(line.substring(start + 1, end));
			}
		}
		individualResponseCode.add(line.substring(end + 1, line.length()));
		return individualResponseCode;
	}
	
	private Map<Long, TeleBulkResponseModel> decodeSendSmsResponseJson(Map<Long, String> responseJson) throws Exception{
		ObjectMapper smsResponseMapper = new ObjectMapper();
		Map<Long, TeleBulkResponseModel> stampedResponseObject = new HashMap<>();
		for (Map.Entry<Long, String> singleResponseJson : responseJson.entrySet()) {
				stampedResponseObject.put(singleResponseJson.getKey(), 
						smsResponseMapper.readValue(singleResponseJson.getValue(), TeleBulkResponseModel.class));			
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
	
	
	private List<String> sendSmsRequestFormatter(List<SmsModel> smsList, String smsType) throws Exception {
		
		List<String> formattedJson = new ArrayList<String>();
		List<SmsModel> chunkedList = new ArrayList<SmsModel>();
		
		TeleSendSmsRequest requestBody = new TeleSendSmsRequest();
		requestBody.setOp("SMS");
		requestBody.setUser(userName);
		requestBody.setPass(userPassword);
		requestBody.setServerName("bulksms1.teletalk.com.bd");
		requestBody.setSmsClass("GENERAL");
		requestBody.setValidity("720");
				
		while(!smsList.isEmpty()) {
			Long currentTime = System.currentTimeMillis();
			KeyGeneration keyGen = new KeyGeneration();			
			requestBody.setP_key(keyGen.getPKey(currentTime));
			requestBody.setA_key(keyGen.getAKey(currentTime));	
						
			String smsTextList = "";
			String charcterSet ="";
			String mobileNoList = "";
			
			if(smsType.equalsIgnoreCase("S")) {
				requestBody.setChunk("V");	
				
				int upperLimit = maxChunkSize < smsList.size() ? maxChunkSize : smsList.size();
				chunkedList = smsList.subList(0, upperLimit);
				
				int noOfSms = chunkedList.size();
				String firstId = Integer.toString(chunkedList.get(0).getId());
				String lastId = Integer.toString(chunkedList.get(noOfSms - 1).getId());
				requestBody.setCid(firstId + lastId);
				
				for (int i = 0; i < noOfSms; i++) {
					if (i == 0) {			
						smsTextList += chunkedList.get(i).getSmsText();
						charcterSet += chunkedList.get(i).getSmsLanguage().equalsIgnoreCase("E") ? "ASCII" : "UTF-8" ;
						mobileNoList += chunkedList.get(i).getMobileNo();	
					} else {					
						smsTextList += "|" + chunkedList.get(i).getSmsText();
						charcterSet += "|" + (chunkedList.get(i).getSmsLanguage().equalsIgnoreCase("E") ? "ASCII" : "UTF-8") ;
						mobileNoList += "|" + chunkedList.get(i).getMobileNo();		
					}
				}
			}else {
				requestBody.setChunk("G");
							
				int upperLimit = groupSmsLimit < smsList.size() ? groupSmsLimit : smsList.size();
				chunkedList = smsList.subList(0, upperLimit);
				
				int noOfSms = chunkedList.size();
				String firstId = Integer.toString(chunkedList.get(0).getId());
				String lastId = Integer.toString(chunkedList.get(noOfSms - 1).getId());
				requestBody.setCid(firstId + lastId);
				
				smsTextList += chunkedList.get(0).getSmsText();
				charcterSet += chunkedList.get(0).getSmsLanguage().equalsIgnoreCase("E") ? "ASCII" : "UTF-8" ;	
				
				for (int i = 0; i < noOfSms; i++) {
					if (i == 0) mobileNoList += chunkedList.get(i).getMobileNo();	
					else mobileNoList += "|" + chunkedList.get(i).getMobileNo();		
				}
			}
			
			requestBody.setSms(smsTextList);				
			requestBody.setCharset(charcterSet);
			requestBody.setMobile(mobileNoList);

			String jsonRequestBody = "";
			ObjectMapper objectMapper = new ObjectMapper();
			jsonRequestBody = objectMapper.writeValueAsString(requestBody);
			
			formattedJson.add(jsonRequestBody);
			chunkedList.clear();
		}
				
		return formattedJson;
	}
	
	
	
	@PostConstruct
	public void generateNumberFormat(){
		longCodes = MobileOperatorCode.TELETALK.getLongCode();
		shortCodes = MobileOperatorCode.TELETALK.getShortCode();
		if (isAdditionalOperatorActive) {
			additionalOperatorChecker();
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
