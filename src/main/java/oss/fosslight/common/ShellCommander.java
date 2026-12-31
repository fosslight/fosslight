/*
 * Copyright (c) 2021 LG Electronics Inc.
 * SPDX-License-Identifier: AGPL-3.0-only 
 */

package oss.fosslight.common;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import lombok.extern.slf4j.Slf4j;
import oss.fosslight.CoTopComponent;

@Slf4j
public class ShellCommander extends CoTopComponent {
	
	public static List<String> shellCommandToList(String command) throws Exception {
		Process process = null;
		InputStream is = null;
		InputStreamReader isr = null;
		BufferedReader br = null;
		List<String> list = new ArrayList<>();
		
		try {
			process = Runtime.getRuntime().exec(command);
			is = process.getInputStream();
			isr = new InputStreamReader(is);
			br = new BufferedReader(isr);
			String line;
			
			while ((line = br.readLine()) != null) {
				list.add(line);
			}
			
		} finally {
			if (br != null) { 
				try {br.close();} catch (Exception e) {}
			}
			
			if (isr != null) {
				try {isr.close();} catch (Exception e) {}
			}
			
			if (is != null) {
				try {is.close();} catch (Exception e) {}
			}
			
			if (process != null) {
				try {process.destroy();} catch (Exception e) {}
			}
	}
		return list;
	}
	
	public static List<String> shellCommandToList(String[] command) throws Exception {
		Process process = null;
		InputStream is = null;
		InputStreamReader isr = null;
		BufferedReader br = null;
		List<String> list = new ArrayList<>();
		
		try {
			process = Runtime.getRuntime().exec(command);
			is = process.getInputStream();
			isr = new InputStreamReader(is);
			br = new BufferedReader(isr);
			String line;
			
			while ((line = br.readLine()) != null) {
				list.add(line);
			}
		} finally {
			if (br != null) { 
				try {br.close();} catch (Exception e) {}
			}
			
			if (isr != null) {
				try {isr.close();} catch (Exception e) {}
			}
			
			if (is != null) {
				try {is.close();} catch (Exception e) {}
			}
			
			if (process != null) {
				try {process.destroy();} catch (Exception e) {}
			}
		}
		
		return list;
	}
	
	public static void shellCommandWaitFor(String command) throws Exception {
		Process process = null;
		InputStream is = null;
		InputStreamReader isr = null;
		BufferedReader br = null;
		
		try {
			process = Runtime.getRuntime().exec(command);
			is = process.getInputStream();
			isr = new InputStreamReader(is);
			br = new BufferedReader(isr);
			String line;
			
			while ((line = br.readLine()) != null) {
				log.debug("ShellCommander : "+line);
			}
		} finally {
			if (br != null) { 
				try {br.close();} catch (Exception e) {}
			}
			
			if (isr != null) {
				try {isr.close();} catch (Exception e) {}
			}
			
			if (is != null) {
				try {is.close();} catch (Exception e) {}
			}
			
			if (process != null) {
				try {process.destroy();} catch (Exception e) {}
			}
		}
	}
	
	// Execute command arguments directly without invoking a shell and drain process streams
	public static void shellCommandWaitFor(String[] command) throws Exception {
	    if (command == null || command.length == 0) {
	        throw new IllegalArgumentException("Command array must not be empty.");
	    }

	    Process process = null;
	    try {
	        ProcessBuilder processBuilder = new ProcessBuilder(command);
	        processBuilder.redirectErrorStream(true);

	        process = processBuilder.start();

	        // Drain process output to prevent buffer deadlock during waitFor
	        try (InputStream is = process.getInputStream();
	        	BufferedReader reader = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8))) {
	            while (reader.readLine() != null) {
	                // Consume output stream
	            }
	        }

	        int exitCode = process.waitFor();
	        log.debug("Process exited with code: {}", exitCode);
	    } catch (Exception e) {
	        log.error(e.getMessage(), e);
	        throw new Exception(e);
	    } finally {
	        if (process != null) {
	            try {
	                process.destroy();
	            } catch (Exception e2) {
	                log.debug(e2.getMessage(), e2);
	            }
	        }
	    }
	}
	
//	public static void shellCommandWaitFor(String[] command) throws Exception {
//		Process process = null;
//		
//		try {
//			process = Runtime.getRuntime().exec(command);
//			process.waitFor(); 
//		} catch (Exception e) {
//			log.error(e.getMessage(), e);
//			
//			throw new Exception(e);
//		} finally {
//			if (process != null) {
//				try {
//					process.destroy();
//				} catch (Exception e2) {}
//			}
//		}
//	}
	
	public static boolean shellCommandWaitForIgnoreException(String[] command) throws Exception {
		Process process = null;
		try {
			process = Runtime.getRuntime().exec(command);
			process.waitFor();
			return true;
		} catch (Exception e) {
			log.error(e.getMessage(), e);
			//throw new Exception(e);
			return false;
		} finally {
			if (process != null) {
				try {
					process.destroy();
				} catch (Exception e2) {}
			}
		}
	}
}
