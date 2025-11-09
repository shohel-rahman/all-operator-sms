package com.desco.sms.model;

import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@NoArgsConstructor
@AllArgsConstructor
@Getter
@Setter
public class GpSmsRequest {

	private String username;
	private String password;
	private String apicode;
	private String[] msisdn;
	private String countrycode;
	private String cli;
	private String messagetype;
	private String message;
	private String clienttransid;
	private String bill_msisdn;
	private String tran_type;
	private String request_type;
	private String rn_code;

	public void setFixedFields() {
		setCountrycode("880");
		setBill_msisdn("01713016120");
		setRn_code("71");
	}

	public void setClienttransid(String id) {
		
		if(id.length() <=11) {
			this.clienttransid = id + "-" + System.currentTimeMillis();
		}
		else this.clienttransid = id;
		int padding = 25 - this.clienttransid.length();
		for(int i=0;i<padding; i++) {
			this.clienttransid += "D";
		}		

	}

}
