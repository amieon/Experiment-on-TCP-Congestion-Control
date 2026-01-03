package com.ouc.tcp.test;

import java.util.zip.CRC32;

import com.ouc.tcp.message.TCP_HEADER;
import com.ouc.tcp.message.TCP_PACKET;

public class CheckSum {

    /*计算TCP报文段校验和：只需校验TCP首部中的seq、ack和sum，以及TCP数据字段*/
    public static short computeChkSum(TCP_PACKET tcpPack) {
        int checkSum = 0;
        TCP_HEADER header=tcpPack.getTcpH();
        int[] data=tcpPack.getTcpS().getData();

        // 1. 校验首部中的 seq (32位，拆分成两个16位累加)
        int seq = header.getTh_seq();
        checkSum += (seq >> 16) & 0xFFFF; // 高16位
        checkSum += seq & 0xFFFF;         // 低16位

        // 2. 校验首部中的 ack (32位，拆分成两个16位累加)
        int ack = header.getTh_ack();
        checkSum += (ack >> 16) & 0xFFFF; // 高16位
        checkSum += ack & 0xFFFF;         // 低16位

        checkSum += 0;
        if (data != null) {
            for (int i = 0; i < data.length; i++) {
                int val = data[i];
                // 同样将 32 位数据拆分成两个 16 位累加
                checkSum += (val >> 16) & 0xFFFF;
                checkSum += val & 0xFFFF;
            }
        }

        while ((checkSum >> 16) != 0) {
            checkSum = (checkSum & 0xFFFF) + (checkSum >> 16);
        }

        return (short) checkSum;
    }

}