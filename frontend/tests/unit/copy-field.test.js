/** O campo que se copia: nunca diz que copiou o que não copiou. */
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { copyField } from '../../src/shared/components/copy-field.js';

let writeText;

/** Um campo na página, com os textos que o teste confere. */
function field() {
  const { element, button } = copyField({
    id: 'code',
    label: 'Código',
    value: 'CODIGO-SEM-VALOR',
    copyText: 'Copiar',
    copiedText: 'Copiado',
    copiedMessage: 'Foi copiado.',
    failedMessage: 'Copie à mão.',
  });
  document.body.append(element);
  return { button, input: element.querySelector('input'), status: element.querySelector('p') };
}

beforeEach(() => {
  writeText = vi.fn().mockResolvedValue(undefined);
  vi.stubGlobal('navigator', { clipboard: { writeText } });
});

afterEach(() => document.body.replaceChildren());

describe('copyField', () => {
  it('shows the whole value in a field that is named and cannot be changed', () => {
    const { input } = field();
    expect(document.querySelector('label').htmlFor).toBe(input.id);
    expect(input.value).toBe('CODIGO-SEM-VALOR');
    expect(input.readOnly).toBe(true);
  });

  it('copies the value and says so, in the button and in a status', async () => {
    const { button, status } = field();
    expect(status.getAttribute('role')).toBe('status');
    expect(button.querySelector('.nx-icon--done')).toBeNull();

    button.click();
    await vi.waitFor(() => expect(status.textContent).toBe('Foi copiado.'));

    expect(writeText).toHaveBeenCalledWith('CODIGO-SEM-VALOR');
    expect(button.textContent).toBe('Copiado');
    expect(button.querySelector('.nx-icon--done')).not.toBeNull();
  });

  it('when the browser refuses, selects the value and tells how to copy it', async () => {
    writeText.mockRejectedValue(new DOMException('denied', 'NotAllowedError'));
    const { button, input, status } = field();

    button.click();
    await vi.waitFor(() => expect(status.textContent).toBe('Copie à mão.'));

    expect(button.textContent).toBe('Copiar');
    expect(button.querySelector('.nx-icon--done')).toBeNull();
    expect(document.activeElement).toBe(input);
    expect([input.selectionStart, input.selectionEnd]).toEqual([0, input.value.length]);
  });

  it('copies again when asked again', async () => {
    const { button, status } = field();
    button.click();
    await vi.waitFor(() => expect(status.textContent).toBe('Foi copiado.'));
    status.textContent = '';
    button.click();
    await vi.waitFor(() => expect(status.textContent).toBe('Foi copiado.'));
    expect(writeText).toHaveBeenCalledTimes(2);
    expect(button.querySelectorAll('svg')).toHaveLength(1);
  });
});
