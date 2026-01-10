package com.ouc.tcp.test;

import java.util.TimerTask;
import com.ouc.tcp.client.Client;
import com.ouc.tcp.message.TCP_PACKET;

/**
 * GBN重传任务类
 * 继承自 TimerTask，用于在计时器超时时执行批量重传
 */
public class TaskPacketsRetrans extends TimerTask {
    private Client senderClient;
    private TCP_PACKET[] packets;

    /* 构造函数：传入客户端引用和需要重传的所有数据包数组 */
    public TaskPacketsRetrans(Client client, TCP_PACKET[] packets4Retrans) {
        super();
        this.senderClient = client;
        this.packets = packets4Retrans;
    }

    @Override
    /* 核心逻辑：超时后，循环发送数组中的每一个包 */
    public void run() {
        if (packets != null && packets.length > 0) {
            for (int i = 0; i < packets.length; i++) {
                // 调用底层的发送接口重传每一个包
                senderClient.send(packets[i]);
            }
        }
    }
}