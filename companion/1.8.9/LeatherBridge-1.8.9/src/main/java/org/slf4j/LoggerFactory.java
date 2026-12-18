package org.slf4j;

public class LoggerFactory {
    public static Logger getLogger(String name) {
        final org.apache.logging.log4j.Logger logger = org.apache.logging.log4j.LogManager.getLogger(name);
        return new Logger() {
            public void info(String msg) { logger.info(msg); }
            public void info(String msg, Throwable t) { logger.info(msg, t); }
            public void error(String msg) { logger.error(msg); }
            public void error(String msg, Throwable t) { logger.error(msg, t); }
            public void warn(String msg) { logger.warn(msg); }
            public void warn(String msg, Throwable t) { logger.warn(msg, t); }
        };
    }
}
