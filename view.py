import pandas as pd
import matplotlib.pyplot as plt
import numpy as np
import os

# ==================== 配置区 ====================
csv_file = 'reno_round_data.csv'
# ================================================

def plot_reno_features():
    if not os.path.exists(csv_file):
        print(f"错误：找不到文件 {csv_file}")
        return

    # 1. 加载数据
    df = pd.read_csv(csv_file)
    # 取每个轮次的最后状态用于画主曲线
    df_main = df.groupby('Round').last().reset_index()

    # 使用 matplotlib 内置的样式
    plt.style.use('ggplot')
    fig, ax = plt.subplots(figsize=(14, 8))

    # 2. 绘制 cwnd 主曲线（体现锯齿状特征）
    ax.plot(df_main['Round'], df_main['cwnd'], color='#1f77b4', linewidth=2,
            marker='o', markersize=3, label='TCP Reno cwnd')
    ax.fill_between(df_main['Round'], df_main['cwnd'], color='#1f77b4', alpha=0.1)

    # 3. 绘制 ssthresh 阶梯线
    if 'ssthresh' in df_main.columns:
        ax.step(df_main['Round'], df_main['ssthresh'], where='post',
                color='#d62728', linestyle='--', linewidth=1.5, label='ssthresh')

    # 4. 关键点标注：体现 Reno 的快恢复
    # 查找快恢复开始点
    fr_events = df[df['Type'] == 'FastRecoveryStart']
    for _, row in fr_events.iterrows():
        # 绿色三角形标注
        ax.scatter(row['Round'], row['cwnd'], color='green', marker='^', s=100, zorder=5)
        # 标注文字：体现“乘法减小”但不掉到1
        ax.annotate('Fast Recovery\n(cwnd ≈ ssthresh + 3)',
                    xy=(row['Round'], row['cwnd']),
                    xytext=(row['Round']+2, row['cwnd']+4),
                    arrowprops=dict(arrowstyle='->', color='green'),
                    fontsize=10, color='green', fontweight='bold')

    # 查找超时点
    timeout_events = df[df['Type'] == 'Timeout']
    for _, row in timeout_events.iterrows():
        # 黑色叉号标注
        ax.scatter(row['Round'], row['cwnd'], color='black', marker='x', s=100, zorder=5)
        ax.annotate('Timeout (cwnd=1)',
                    xy=(row['Round'], row['cwnd']),
                    xytext=(row['Round']-5, row['cwnd']+6),
                    arrowprops=dict(arrowstyle='->', color='black'),
                    fontsize=10, color='black')

    # 5. 图表修饰
    ax.set_title('TCP Reno Congestion Control: Fast Recovery Analysis', fontsize=16)
    ax.set_xlabel('Transmission Rounds', fontsize=12)
    ax.set_ylabel('Window Size (Packets)', fontsize=12)
    ax.grid(True, linestyle=':', alpha=0.6)
    ax.legend(loc='upper left')

    plt.tight_layout()
    plt.savefig('reno_analysis_fixed.png', dpi=300)
    plt.show()

if __name__ == "__main__":
    plot_reno_features()