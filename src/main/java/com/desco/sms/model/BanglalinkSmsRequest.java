package com.desco.sms.model;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@AllArgsConstructor
@NoArgsConstructor
public class BanglalinkSmsRequest {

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
		setBill_msisdn("01969916120");
		setRn_code("91");
	}

	public void setClienttransid(String id) {
		if(id.length() + 13 < 37)
			this.clienttransid = id + System.currentTimeMillis();
		else this.clienttransid = id;
	}
}
