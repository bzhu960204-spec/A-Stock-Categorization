// @vitest-environment jsdom
import { afterEach, describe, expect, it, vi } from 'vitest';
import { cleanup, fireEvent, render, screen } from '@testing-library/react';
import CategorySidebar from './CategorySidebar';
import { FeedbackProvider } from './shared/ui/feedback/FeedbackProvider';

const conflict = { response: { status: 409, data: { message: '分类「AI」已存在' } } };

function setup(props: {
  onAdd?: (name: string) => Promise<void>;
  onUpdate?: (id: number, name: string) => Promise<void>;
}) {
  render(
    <FeedbackProvider>
      <CategorySidebar
        categories={[{ id: 1, name: 'AI' }]}
        filter={null}
        onSelect={() => {}}
        onAdd={props.onAdd ?? (async () => {})}
        onUpdate={props.onUpdate ?? (async () => {})}
        onDelete={() => {}}
      />
    </FeedbackProvider>,
  );
}

function addFolder(name: string) {
  fireEvent.click(screen.getByTitle('新增分类'));
  fireEvent.change(screen.getByPlaceholderText('分类名称'), { target: { value: name } });
  fireEvent.keyDown(screen.getByPlaceholderText('分类名称'), { key: 'Enter' });
}

afterEach(cleanup);

describe('CategorySidebar', () => {
  it('shows the backend message and keeps the input open when adding fails', async () => {
    const onAdd = vi.fn().mockRejectedValue(conflict);
    setup({ onAdd });
    addFolder(' AI ');

    expect((await screen.findByRole('alert')).textContent).toBe('分类「AI」已存在');
    expect(onAdd).toHaveBeenCalledWith('AI');
    expect((screen.getByPlaceholderText('分类名称') as HTMLInputElement).value).toBe(' AI ');
  });

  it('closes the input after a successful add', async () => {
    setup({ onAdd: vi.fn().mockResolvedValue(undefined) });
    addFolder('新分类');

    await vi.waitFor(() => expect(screen.queryByPlaceholderText('分类名称')).toBeNull());
    expect(screen.queryByRole('alert')).toBeNull();
  });

  it('keeps the rename input open when renaming fails', async () => {
    setup({ onUpdate: vi.fn().mockRejectedValue(conflict) });
    fireEvent.click(screen.getByTitle('编辑'));
    const input = screen.getByDisplayValue('AI');
    fireEvent.change(input, { target: { value: 'B' } });
    fireEvent.keyDown(input, { key: 'Enter' });

    expect((await screen.findByRole('alert')).textContent).toBe('分类「AI」已存在');
    expect(screen.getByDisplayValue('B')).toBeTruthy();
  });
});
