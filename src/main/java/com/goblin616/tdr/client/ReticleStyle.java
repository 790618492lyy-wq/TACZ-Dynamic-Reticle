package com.goblin616.tdr.client;

/**
 * 准星外观样式。形状由武器类型配置决定（默认映射见 DRConfig），
 * 数值全部来自 TACZ 散射数据，不针对武器类型做任何弹道判断。
 */
public enum ReticleStyle {
    /** 四向外线：上、下、左、右（步枪/冲锋枪/机枪） */
    CROSS,
    /** 三向外线：下、左、右，无上方外线（狙击枪/手枪） */
    CROSS_NO_TOP,
    /** 四段弧形括号（霰弹枪） */
    BRACKETS,
    /** 整圈（重型武器静态准星） */
    CIRCLE
}
