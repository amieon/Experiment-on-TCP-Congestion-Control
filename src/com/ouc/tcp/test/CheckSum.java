package com.ouc.tcp.test;
import com.ouc.tcp.message.TCP_HEADER;
import com.ouc.tcp.message.TCP_PACKET;

public class CheckSum {

    public static short computeChkSum(TCP_PACKET tcpPack) {
        int checkSum = 0;
        TCP_HEADER header = tcpPack.getTcpH();
        int[] data = tcpPack.getTcpS().getData();

        // 校验首部中的 sequence (32位，拆分成两个16位累加)
        int sequence = header.getTh_seq();
        checkSum += (sequence >> 16) & 0xFFFF; // 高16位
        checkSum += sequence & 0xFFFF;         // 低16位

        // 校验首部中的 ack (32位，拆分成两个16位累加)
        int ack = header.getTh_ack();
        checkSum += (ack >> 16) & 0xFFFF; // 高16位
        checkSum += ack & 0xFFFF;         // 低16位

        checkSum += 0;
        if (data != null) {
            for (int i = 0; i < data.length; i += 1) {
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
