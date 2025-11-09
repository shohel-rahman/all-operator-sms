package com.desco.sms.model;

import java.time.LocalDateTime;

import javax.persistence.Column;
import javax.persistence.Entity;
import javax.persistence.Id;
import javax.persistence.Table;

import org.hibernate.annotations.DynamicUpdate;


import lombok.Data;

@Data
@Entity
@DynamicUpdate
@Table(name = "SMS_QUEUE" , schema = "SMS_STORAGE")
//@Table(name = "SMS_QUEUE" , schema = "SHOHEL")
public class SmsModel {

	@Id
	@Column(name = "ID")
	private Integer id;

	@Column(name = "MOBILE_NO")
	private String mobileNo;

	@Column(name = "SMS_TEXT", columnDefinition = "nvarchar2")
	private String smsText;

	@Column(name = "SENT_DATE")
	private LocalDateTime sentDate;

	@Column(name = "SENT_STATUS")
	private String sentStatus;

	@Column(name = "OPERATOR_ID")
	private String operatorId;

	@Column(name = "HANDSET_DELIVERY")
	private String handsetDelivery;

	@Column(name = "SENDER_EID")
	private String senderId;

	@Column(name = "TRACKING_NUMBER")
	private String trackingNumber;

	@Column(name = "APPLICATION_NAME")
	private String applicationName;

	@Column(name = "PRIORITY")
	private Integer priority;

	@Column(name = "SMS_TYPE")
	private String smsType;

	@Column(name = "SMS_LANGUAGE")
	private String smsLanguage;

	@Column(name = "PULL_DATE")
	private LocalDateTime pullDate;

}
