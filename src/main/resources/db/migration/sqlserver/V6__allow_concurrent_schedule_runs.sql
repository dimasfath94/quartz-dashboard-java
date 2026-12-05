UPDATE QRTZ_JOB_DETAILS
SET IS_NONCONCURRENT = '0'
WHERE JOB_CLASS_NAME = 'com.corescheduler.jobs.RegisteredJob';
