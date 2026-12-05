import { formatInteger } from '@/shared/lib/format';
import { createReportPdfDocument } from '@/shared/lib/pdf-report';
import { getReceiptReportDocument } from './receiptReport';
import type { ReceiptReportSnapshot } from './receiptReportTypes';

/** 같은 문서의 전체 입금·합계를 A4에 이어 출력하고 이미지도 이 PDF에서 변환합니다. */
export async function createReceiptReportPdf(data: ReceiptReportSnapshot): Promise<Blob> {
  const [{
    autoTable
  }, pdf] = await Promise.all([import('jspdf-autotable'), createReportPdfDocument()]);
  const report = getReceiptReportDocument(data);
  // 새 팔레트를 만들지 않고 화면의 공통 색상 토큰을 출력에도 적용합니다.
  const tokens = getComputedStyle(document.documentElement);
  const color = (name: string) => tokens.getPropertyValue(name).trim();
  const palette = {
    text: color('--foreground'),
    muted: color('--sub-text'),
    primary: color('--primary'),
    border: color('--border'),
    soft: color('--background'),
    blue: color('--button-primary-background'),
    success: color('--success'),
    successText: color('--success-dark'),
    card: color('--card')
  };
  // CSS 최적화로 #ffffff가 #fff가 되어도 같은 채널 값으로 섞도록 축약형을 먼저 펼칩니다.
  const [success, card] = [palette.success, palette.card].map((value) => value.replace(/^#([0-9a-f])([0-9a-f])([0-9a-f])$/i, '#$1$1$2$2$3$3'));
  // 화면의 확정 배지와 같이 Success 9%와 Card를 섞은 배경을 사용합니다.
  const successBackground = `#${[1, 3, 5].map((offset) => Math.round(parseInt(success.slice(offset, offset + 2), 16) * 0.09 + parseInt(card.slice(offset, offset + 2), 16) * 0.91).toString(16).padStart(2, '0')).join('')}`;
  const value = (item: string | bigint) => typeof item === 'bigint' ? `${formatInteger(item)}원` : item;
  pdf.setProperties({
    title: report.title,
    subject: report.description,
    creator: '모아홈'
  });
  pdf.setFont('Pretendard', 'bold');
  pdf.setFontSize(18);
  pdf.setTextColor(palette.text);
  // 등록된 긴 이름은 줄바꿈하고 그 높이를 기준으로 요약과 표를 배치합니다.
  const title = pdf.splitTextToSize(report.title, 184) as string[];
  pdf.text(title, 13, 22);
  let cursor = 26 + title.length * 7;
  pdf.setFont('Pretendard', 'normal');
  pdf.setFontSize(10);
  pdf.setTextColor(palette.muted);
  const description = pdf.splitTextToSize(report.description, 184) as string[];
  pdf.text(description, 13, cursor);
  cursor += description.length * 5 + 6;
  pdf.setFillColor(palette.blue);
  pdf.roundedRect(13, cursor, 184, 21, 2, 2, 'F');
  pdf.setFontSize(9);
  pdf.text('입금 건수', 18, cursor + 7);
  pdf.text('입금 합계', 105, cursor + 7);
  pdf.setFont('Pretendard', 'bold');
  pdf.setTextColor(palette.primary);
  pdf.setFontSize(13);
  pdf.text(String(report.total![1]), 18, cursor + 15);
  pdf.text(value(report.total![2]), 105, cursor + 15);
  autoTable(pdf, {
    startY: cursor + 28,
    margin: {
      top: 20,
      bottom: 28,
      left: 13,
      right: 13
    },
    head: [report.columns.map((column) => column.label)],
    body: report.rows.length ? report.rows.map((row) => row.map(value)) : [[{
      content: '확정된 입금 내역이 없습니다.',
      colSpan: 4
    }]],
    foot: [report.total!.map(value)],
    showHead: 'everyPage',
    showFoot: 'lastPage',
    rowPageBreak: 'avoid',
    theme: 'plain',
    styles: {
      font: 'Pretendard',
      fontSize: 10,
      textColor: palette.text,
      cellPadding: 3,
      minCellHeight: 10,
      valign: 'middle',
      overflow: 'linebreak',
      lineColor: palette.border,
      lineWidth: {
        bottom: 0.1
      }
    },
    headStyles: {
      fillColor: palette.soft,
      fontStyle: 'bold'
    },
    footStyles: {
      fillColor: palette.blue,
      fontStyle: 'bold'
    },
    alternateRowStyles: {
      fillColor: palette.soft
    },
    didParseCell: (cell) => {
      if (cell.column.index === 2)
        cell.cell.styles.halign = 'right';
      if (cell.column.index === 3)
        cell.cell.styles.halign = 'center';
      if (cell.section === 'body' && cell.column.index === 3 && cell.cell.raw === '확정')
        cell.cell.text = [];
    },
    didDrawCell: (cell) => {
      if (cell.section !== 'body' || cell.column.index !== 3 || cell.cell.raw !== '확정')
        return;
      // 줄바꿈으로 높아진 행에서도 상태 배지는 셀의 가운데에 고정합니다.
      const centerX = cell.cell.x + cell.cell.width / 2;
      const centerY = cell.cell.y + cell.cell.height / 2;
      pdf.saveGraphicsState();
      pdf.setFillColor(successBackground);
      pdf.roundedRect(centerX - 7, centerY - 3, 14, 6, 3, 3, 'F');
      pdf.setFont('Pretendard', 'bold');
      pdf.setFontSize(9);
      pdf.setTextColor(palette.successText);
      pdf.text('확정', centerX, centerY + 1, {
        align: 'center'
      });
      pdf.restoreGraphicsState();
    },
    columnStyles: {
      0: {
        cellWidth: 34
      },
      1: {
        cellWidth: 76
      },
      2: {
        cellWidth: 48,
        halign: 'right'
      },
      3: {
        cellWidth: 26,
        halign: 'center'
      }
    }
  });
  const pages = pdf.getNumberOfPages();
  for (let page = 1; page <= pages; page++) {
    pdf.setPage(page);
    pdf.setFont('Pretendard', 'normal');
    pdf.setFontSize(8);
    pdf.setTextColor(palette.muted);
    pdf.text(pdf.splitTextToSize(report.note, 184) as string[], 13, 277);
    pdf.text(`${page} / ${pages}`, 197, 291, {
      align: 'right'
    });
  }

  return pdf.output('blob');
}
