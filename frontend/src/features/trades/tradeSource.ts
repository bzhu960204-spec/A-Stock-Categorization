import {
  createTrade,
  createTradeCategory,
  deleteTrade,
  deleteTradeCategory,
  getTradeCategories,
  getTrades,
  searchTrades,
  updateTrade,
  updateTradeCategory,
  updateTradeRating,
  type Trade,
  type TradeCategory,
} from '../../api';
import type { DocSource } from '../docs/docQueries';

export const tradeSource: DocSource<Trade, TradeCategory> = {
  scope: 'trades',
  getCategories: async signal => (await getTradeCategories(signal)).data,
  list: async (categoryId, signal) => (await getTrades(categoryId == null ? undefined : { categoryId }, signal)).data,
  search: async (keyword, signal) => (await searchTrades(keyword, signal)).data,
  createCategory: async name => (await createTradeCategory({ name })).data,
  updateCategory: (id, name) => updateTradeCategory(id, { name }),
  deleteCategory: deleteTradeCategory,
  create: async payload => (await createTrade(payload)).data,
  update: async (id, payload) => (await updateTrade(id, payload)).data,
  rate: async (id, rating) => (await updateTradeRating(id, rating)).data,
  remove: deleteTrade,
};
