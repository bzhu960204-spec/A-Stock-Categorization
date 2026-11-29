import type { ModuleId } from './modules';

/** Home page navigation; the Ctrl+K palette offers the same modules. */
export interface Module {
  id: ModuleId;
  label: string;
  labelEn: string;
  description: string;
  icon: string;
}

export interface ModuleGroup {
  groupLabel: string;
  groupLabelEn: string;
  modules: Module[];
}

export const MODULE_GROUPS: ModuleGroup[] = [
  {
    groupLabel: '研究工具',
    groupLabelEn: 'RESEARCH',
    modules: [
      {
        id: 'stocks',
        label: '个股信息',
        labelEn: 'STOCK INFO',
        description: '追踪个股基本情况、竞争分析、研究文档与操作时间轴',
        icon: '📈',
      },
      {
        id: 'research',
        label: '行业研报',
        labelEn: 'SECTOR RESEARCH',
        description: '按行业分类整理研究报告，支持富文本编辑',
        icon: '📋',
      },
      {
        id: 'techcycle',
        label: '技术周期',
        labelEn: 'TECH CYCLE',
        description: '记录不同技术与板块的发展周期与趋势时间线',
        icon: '⏱',
      },
    ],
  },
  {
    groupLabel: '宏观监测',
    groupLabelEn: 'MACRO',
    modules: [
      {
        id: 'liquidity',
        label: '美元流动性监测',
        labelEn: 'LIQUIDITY MONITOR',
        description: '追踪 SOFR、IORB、准备金、逆回购、TGA 等美元流动性指标，生成趋势图与周报',
        icon: '💧',
      },
      {
        id: 'market-valuation',
        label: '美股估值监测',
        labelEn: 'MARKET VALUATION',
        description: '追踪 CAPE、巴菲特指标、股权风险溢价、远期 PE 与指数盈利能力，判断美股估值冷热',
        icon: '🌡️',
      },
    ],
  },
  {
    groupLabel: '记录工具',
    groupLabelEn: 'JOURNAL',
    modules: [
      {
        id: 'ideas',
        label: '赚钱 Idea',
        labelEn: 'IDEA VAULT',
        description: '记录赚钱想法与投资逻辑，支持分类、加星与全文搜索',
        icon: '💡',
      },
      {
        id: 'trades',
        label: '交易记录',
        labelEn: 'TRADE LOG',
        description: '记录成功失败的交易与经验，错过的机会，用于复盘总结',
        icon: '📒',
      },
      {
        id: 'valuation',
        label: '估值比较',
        labelEn: 'VALUATION',
        description: '记录不同公司各时间节点的估值快照（PE/PS/NTM/毛利率等），横向对比分析',
        icon: '📊',
      },
    ],
  },
  {
    groupLabel: '时间线',
    groupLabelEn: 'TIMELINE',
    modules: [
      {
        id: 'calendar',
        label: '市场日历',
        labelEn: 'MARKET CALENDAR',
        description: '记录影响金融市场的重要事件，按月浏览与管理',
        icon: '🗓',
      },
      {
        id: 'earnings-calendar',
        label: '财报日历',
        labelEn: 'EARNINGS CALENDAR',
        description: '拉取美股大盘股财报发布日程，按月浏览、板块筛选与记录笔记',
        icon: '📈',
      },
    ],
  },
  {
    groupLabel: '系统',
    groupLabelEn: 'SYSTEM',
    modules: [
      {
        id: 'archive',
        label: '归档中心',
        labelEn: 'ARCHIVE',
        description: '集中查看与管理各模块的归档内容，随时恢复或彻底删除',
        icon: '📦',
      },
    ],
  },
];
