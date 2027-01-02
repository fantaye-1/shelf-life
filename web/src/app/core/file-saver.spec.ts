import { attachmentFileName } from './file-saver';

describe('attachmentFileName', () => {
  it('reads a quoted or plain file name', () => {
    expect(attachmentFileName('attachment; filename="shelflife-waste-2026-10-to-2026-11.csv"', 'x.csv'))
      .toBe('shelflife-waste-2026-10-to-2026-11.csv');
    expect(attachmentFileName('attachment; filename=waste.csv', 'x.csv')).toBe('waste.csv');
  });

  it('falls back when there is no usable name', () => {
    expect(attachmentFileName(null, 'x.csv')).toBe('x.csv');
    expect(attachmentFileName('attachment', 'x.csv')).toBe('x.csv');
    expect(attachmentFileName('attachment; filename=""', 'x.csv')).toBe('x.csv');
    expect(attachmentFileName('attachment; filename="..."', 'x.csv')).toBe('x.csv');
  });

  it('never lets the name reach another folder', () => {
    expect(attachmentFileName('attachment; filename="../../etc/passwd"', 'x.csv')).toBe('_.._etc_passwd');
  });
});
