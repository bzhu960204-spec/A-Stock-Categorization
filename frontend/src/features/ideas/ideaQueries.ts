import { useQuery, useQueryClient, type QueryClient } from '@tanstack/react-query';
import {
  archiveIdea,
  archiveIdeaCategory,
  createIdea,
  createIdeaCategory,
  createIdeaComment,
  deleteIdea,
  deleteIdeaAttachment,
  deleteIdeaCategory,
  deleteIdeaComment,
  getArchivedIdeas,
  getIdeaAttachments,
  getIdeaCategories,
  getIdeaComments,
  getIdeas,
  searchIdeas,
  unarchiveIdea,
  unarchiveIdeaCategory,
  updateIdea,
  updateIdeaCategory,
  updateIdeaComment,
  updateIdeaRating,
  uploadIdeaAttachment,
  type Idea,
  type IdeaAttachment,
  type IdeaCategory,
  type IdeaComment,
} from '../../api';
import { docKeys, type DocSource } from '../docs/docQueries';
import { findInList } from '../search/useOpenFromUrl';

export const ideaSource: DocSource<Idea, IdeaCategory> = {
  scope: 'ideas',
  getCategories: async signal => (await getIdeaCategories(signal)).data,
  list: async (categoryId, signal) => (await getIdeas(categoryId == null ? undefined : { categoryId }, signal)).data,
  search: async (keyword, signal) => (await searchIdeas(keyword, signal)).data,
  createCategory: async name => (await createIdeaCategory({ name })).data,
  updateCategory: (id, name) => updateIdeaCategory(id, { name }),
  deleteCategory: deleteIdeaCategory,
  create: async payload => (await createIdea(payload)).data,
  update: async (id, payload) => (await updateIdea(id, payload)).data,
  rate: async (id, rating) => (await updateIdeaRating(id, rating)).data,
  remove: deleteIdea,
};

const keys = docKeys(ideaSource.scope);
const attachmentsKey = (ideaId: number | null) => [ideaSource.scope, 'attachments', ideaId] as const;
const commentsKey = (ideaId: number | null) => [ideaSource.scope, 'comments', ideaId] as const;

const EMPTY: never[] = [];

/** An idea for the Ctrl+K deep link, from the cached list the module shows (all active ideas, or the archive). */
export function findIdea(queryClient: QueryClient, id: number, archived: boolean) {
  return archived
    ? findInList(queryClient, keys.archived, async signal => (await getArchivedIdeas(signal)).data, id)
    : findInList(queryClient, keys.list(null), signal => ideaSource.list(null, signal), id);
}

export function useArchivedIdeas(enabled: boolean) {
  const query = useQuery({
    queryKey: keys.archived,
    queryFn: async ({ signal }) => (await getArchivedIdeas(signal)).data,
    enabled,
  });
  return { archived: query.data ?? (EMPTY as Idea[]), loading: enabled && query.isPending };
}

/** Archive / restore operations; each invalidates every list the item may move between. */
export function useIdeaArchive() {
  const queryClient = useQueryClient();
  const refresh = (categories: boolean) =>
    Promise.all([
      queryClient.invalidateQueries({ queryKey: keys.items }),
      categories ? queryClient.invalidateQueries({ queryKey: keys.categories }) : undefined,
    ]);
  return {
    archive: async (idea: Idea) => {
      await archiveIdea(idea.id);
      await refresh(false);
    },
    // Restoring a single idea can make its archived folder active again.
    unarchive: async (idea: Idea) => {
      await unarchiveIdea(idea.id);
      await refresh(true);
    },
    archiveFolder: async (cat: IdeaCategory) => {
      await archiveIdeaCategory(cat.id);
      await refresh(true);
    },
    unarchiveFolder: async (cat: IdeaCategory) => {
      await unarchiveIdeaCategory(cat.id);
      await refresh(true);
    },
  };
}

export function useIdeaAttachments(ideaId: number | null) {
  const queryClient = useQueryClient();
  const key = attachmentsKey(ideaId);
  const query = useQuery({
    queryKey: key,
    queryFn: async ({ signal }) => (await getIdeaAttachments(ideaId!, signal)).data,
    enabled: ideaId != null,
  });
  const update = (fn: (list: IdeaAttachment[]) => IdeaAttachment[]) =>
    queryClient.setQueryData<IdeaAttachment[]>(key, list => fn(list ?? []));
  return {
    attachments: query.data ?? (EMPTY as IdeaAttachment[]),
    upload: async (file: File) => {
      const att = await uploadIdeaAttachment(ideaId!, file);
      update(list => [att, ...list]);
    },
    remove: async (att: IdeaAttachment) => {
      await deleteIdeaAttachment(att.ideaId, att.id);
      update(list => list.filter(a => a.id !== att.id));
    },
  };
}

export function useIdeaComments(ideaId: number | null) {
  const queryClient = useQueryClient();
  const key = commentsKey(ideaId);
  const query = useQuery({
    queryKey: key,
    queryFn: async ({ signal }) => (await getIdeaComments(ideaId!, signal)).data,
    enabled: ideaId != null,
  });
  const update = (fn: (list: IdeaComment[]) => IdeaComment[]) =>
    queryClient.setQueryData<IdeaComment[]>(key, list => fn(list ?? []));
  return {
    comments: query.data ?? (EMPTY as IdeaComment[]),
    add: async (content: string) => {
      const res = await createIdeaComment(ideaId!, content);
      update(list => [...list, res.data]);
    },
    edit: async (id: number, content: string) => {
      const res = await updateIdeaComment(ideaId!, id, content);
      update(list => list.map(c => (c.id === id ? res.data : c)));
    },
    remove: async (id: number) => {
      await deleteIdeaComment(ideaId!, id);
      update(list => list.filter(c => c.id !== id));
    },
  };
}
