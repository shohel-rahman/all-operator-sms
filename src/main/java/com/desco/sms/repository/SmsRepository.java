package com.desco.sms.repository;

import java.util.ArrayList;
import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.desco.sms.model.SmsModel;

public interface SmsRepository extends JpaRepository<SmsModel, Integer> {

	//	String smsQuery = "WITH RankedSMS AS ("
	//	+ "    SELECT SQ.ID, SQ.SMS_TEXT, SQ.MOBILE_NO, SQ.SENT_STATUS, SQ.SENT_DATE, SQ.OPERATOR_ID, SQ.HANDSET_DELIVERY, SQ.SENDER_EID, SQ.TRACKING_NUMBER, ROW_NUMBER() OVER (PARTITION BY SQ.MOBILE_NO ORDER BY SQ.ID) "
	//	+ "    AS full_tbl FROM SMS_STORAGE.SMS_QUEUE_TBL_TEST SQ WHERE trunc(sysdate) - trunc(SQ.CREATE_DATE) <=:smsAge and SQ.SENT_STATUS = 'N' AND "
	//	+ "            (               "
	//	+ "                (LENGTH ( TRIM(SQ.MOBILE_NO) ) = 13 AND SUBSTR ( TRIM (SQ.MOBILE_NO), 1, 5) IN (:operatorCodeLong) ) "
	//	+ "                OR "
	//	+ "                (LENGTH ( TRIM(SQ.MOBILE_NO) ) = 11 AND SUBSTR ( TRIM (SQ.MOBILE_NO), 1, 3) IN (:operatorCodeShort) )"
	//	+ "            ) "
	//	+ "   ) "
	//	+ " SELECT RankedSMS.ID, RankedSMS.SMS_TEXT, RankedSMS.MOBILE_NO, RankedSMS.SENT_STATUS, RankedSMS.SENT_DATE, RankedSMS.OPERATOR_ID, RankedSMS.HANDSET_DELIVERY, "
	//	+ " RankedSMS.SENDER_EID, RankedSMS.TRACKING_NUMBER FROM RankedSMS WHERE RankedSMS.full_tbl = 1 AND ROWNUM <= :rowLimit ORDER BY RankedSMS.ID ASC";
	//FETCH NEXT :rowLimit ROWS ONLY

	String smsQuery = "WITH RankedSMS AS ( "
			+ "    SELECT SQ.ID, SQ.SMS_TEXT, SQ.MOBILE_NO, SQ.SENT_STATUS, SQ.SENT_DATE, SQ.OPERATOR_ID, SQ.HANDSET_DELIVERY, SQ.SENDER_EID, SQ.TRACKING_NUMBER, "
			+ "       SQ.PRIORITY, SQ.PULL_DATE, SQ.APPLICATION_NAME, SQ.SMS_TYPE, SQ.SMS_LANGUAGE, "
			+ " ROW_NUMBER() OVER ( PARTITION BY SQ.MOBILE_NO ORDER BY SQ.PRIORITY ASC, SQ.ID ASC ) as mobile_rank, "
			+ " ROW_NUMBER() OVER ( ORDER BY SQ.PRIORITY ASC, SQ.ID ASC ) as overall_row "
			+ "    FROM SMS_STORAGE.SMS_QUEUE SQ "
			+ "    WHERE trunc(sysdate) - trunc(SQ.CREATE_DATE) <=:smsAge AND SQ.SENT_STATUS = 'N' AND SQ.SMS_TYPE='S' AND NVL(SQ.VALIDITY, SQ.CREATE_DATE + :smsAge) >= sysdate "
			+ "    AND (  "
			+ "        (LENGTH(TRIM(SQ.MOBILE_NO)) = 13 AND SUBSTR(TRIM(SQ.MOBILE_NO), 1, 5) IN (:operatorCodeLong)) "
			+ "        OR "
			+ "        (LENGTH(TRIM(SQ.MOBILE_NO)) = 11 AND SUBSTR(TRIM(SQ.MOBILE_NO), 1, 3) IN (:operatorCodeShort))"
			+ "    )" + ")"
			+ " SELECT RankedSMS.ID, RankedSMS.SMS_TEXT, RankedSMS.MOBILE_NO, RankedSMS.SENT_STATUS, RankedSMS.SENT_DATE, RankedSMS.OPERATOR_ID, "
			+ " RankedSMS.HANDSET_DELIVERY, RankedSMS.SENDER_EID, RankedSMS.TRACKING_NUMBER, RankedSMS.PRIORITY, RankedSMS.PULL_DATE, RankedSMS.APPLICATION_NAME,"
			+ " RankedSMS.SMS_TYPE, RankedSMS.SMS_LANGUAGE "
			+ " FROM RankedSMS WHERE RankedSMS.mobile_rank = 1 "
			+ " ORDER BY RankedSMS.PRIORITY, RankedSMS.ID FETCH FIRST :rowLimit ROWS ONLY";

	@Query(value = smsQuery, nativeQuery = true)
	List<SmsModel> findUnsentSms(ArrayList<String> operatorCodeLong, ArrayList<String> operatorCodeShort, int rowLimit,
			int smsAge);

	String groupSmsQuery = "SELECT SQ.ID, SQ.SMS_TEXT, SQ.MOBILE_NO, SQ.SENT_STATUS, SQ.SENT_DATE, SQ.OPERATOR_ID, SQ.HANDSET_DELIVERY, SQ.SENDER_EID, SQ.TRACKING_NUMBER, "
			+ " SQ.PRIORITY, SQ.PULL_DATE, SQ.APPLICATION_NAME, SQ.SMS_TYPE, SQ.SMS_LANGUAGE FROM SMS_STORAGE.SMS_QUEUE SQ "
			+ " WHERE trunc(sysdate) - trunc(SQ.CREATE_DATE) <= :smsAge AND SQ.SENT_STATUS = 'N' AND SQ.SMS_TYPE='G' "
			+ " AND NVL(SQ.VALIDITY, SQ.CREATE_DATE + :smsAge) >= sysdate AND SQ.TRACKING_NUMBER = ( "
			+ " select min(tracking_number) from SMS_STORAGE.sms_queue sq where sent_status = 'N' and sms_type = 'G' and "
			+ "     ( (LENGTH(TRIM(SQ.MOBILE_NO)) = 13 AND SUBSTR(TRIM(SQ.MOBILE_NO), 1, 5) IN (:operatorCodeLong)) "
			+ "         OR "
			+ "       (LENGTH(TRIM(SQ.MOBILE_NO)) = 11 AND SUBSTR(TRIM(SQ.MOBILE_NO), 1, 3) IN (:operatorCodeShort)) "
			+ "     ) "
			+ "  and NVL(SQ.VALIDITY, SQ.CREATE_DATE + :smsAge) >= sysdate and trunc(sysdate) - trunc(SQ.CREATE_DATE) <= :smsAge ) "		
			+ "    AND ( (LENGTH(TRIM(SQ.MOBILE_NO)) = 13 AND SUBSTR(TRIM(SQ.MOBILE_NO), 1, 5) IN (:operatorCodeLong)) "
			+ "            OR "
			+ "          (LENGTH(TRIM(SQ.MOBILE_NO)) = 11 AND SUBSTR(TRIM(SQ.MOBILE_NO), 1, 3) IN (:operatorCodeShort)) "
			+ "        )  ORDER BY ID FETCH FIRST :rowLimit ROWS ONLY";

	@Query(value = groupSmsQuery, nativeQuery = true)
	List<SmsModel> fetchUnsentGroupSms(ArrayList<String> operatorCodeLong, ArrayList<String> operatorCodeShort,
			int rowLimit, int smsAge);

	String pendingSmsQuery = "select count(mobile_no)  from SMS_STORAGE.SMS_QUEUE where sent_status = 'N' and trunc(sysdate) - trunc(CREATE_DATE) <=:smsAge and"
			+ "                 ("
			+ "                   (LENGTH ( TRIM(MOBILE_NO) ) = 13 AND SUBSTR ( TRIM (MOBILE_NO), 1, 5) IN (:operatorCodeLong) )"
			+ "                  OR "
			+ "                    (LENGTH ( TRIM(MOBILE_NO) ) = 11 AND SUBSTR ( TRIM (MOBILE_NO), 1, 3) IN (:operatorCodeShort) )"
			+ "                 )";

	@Query(value = pendingSmsQuery, nativeQuery = true)
	int pendingSmsCount(ArrayList<String> operatorCodeLong, ArrayList<String> operatorCodeShort, int smsAge);

	//@Query("SELECT new com.desco.sms.projection.DeliverySmsModel(id, mobileNo, operatorId, sentStatus, senderId, trackingNumber) FROM SmsModel WHERE senderId =?1AND trackingNumber='9914010532' AND ROWNUM <= ?2 ORDER BY id ASC")
	//@Query("SELECT id, mobileNo, smsText, sentDate, sentStatus, operatorId, handsetDelivery, senderId, trackingNumber FROM SmsModel WHERE sentStatus <>'N' AND senderId =:senderId AND trackingNumber='9914010532' AND ROWNUM <=:rowLimit ORDER BY id ASC")
	@Query("SELECT sq FROM SmsModel sq WHERE sentStatus <> 'N' AND senderId =:senderId AND handsetDelivery = 'DLR PENDING' AND ((SYSDATE - sentDate) * 24*60) >:waitingMinute AND ROWNUM <= :rowLimit")
	List<SmsModel> findSentSms(@Param("senderId") String senderId, @Param("rowLimit") Long rowLimit, @Param("waitingMinute") int waitingMinute);

	@Query("SELECT COUNT(id) FROM SmsModel WHERE senderId=:senderEid AND handsetDelivery = 'DLR PENDING' AND sentStatus <>'N' AND ((SYSDATE - sentDate) * 24*60) > 2")
	int pendingDlrCount(String senderEid);
}
