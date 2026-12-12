import type { ReportDefinition } from '@/shared/lib/excel-report';
import { formatInteger } from '@/shared/lib/format';
import { formatMonthRange } from '@/shared/lib/month-range';
import { createReportPdfDocument } from '@/shared/lib/pdf-report';
import type { BuildingUseReportDocuments } from './incomeStatementTypes';

/** 세로 A4에 조회 기간에 맞는 표와 현재 잔고를 배치합니다. */
export async function createBuildingUseReportPdf([period, monthly, detail]: BuildingUseReportDocuments, currentMonth: string) {
  const [{
    autoTable
  }, pdf] = await Promise.all([import('jspdf-autotable'), createReportPdfDocument()]);
  const css = getComputedStyle(document.documentElement);
  const color = (token: string) => css.getPropertyValue(token).trim();
  const text = color('--foreground');
  const muted = color('--sub-text');
  const primary = color('--primary-dark');
  const paper = color('--card');
  const header = color('--income-statement-header-background');
  const section = color('--income-statement-section-background');
  const total = color('--income-statement-total-background');
  const border = color('--income-statement-border');
  const negative = color('--income-statement-negative');
  const left = 17;
  const right = 193;
  const width = right - left;
  const tableTop = 49;
  const currentMonthLabel = formatMonthRange({
    startMonth: currentMonth,
    endMonth: currentMonth
  });
  const tableStyles = {
    font: 'Pretendard',
    fontStyle: 'normal' as const,
    fontSize: 14,
    cellPadding: 2.1,
    textColor: text,
    fillColor: paper,
    lineColor: border,
    lineWidth: {
      bottom: 0.15
    },
    valign: 'middle' as const
  };
  let cursor = tableTop;
  let pageTitle = period.title;
  const drawnHeaders = new Set<number>();
  pdf.setProperties({
    title: `${period.title} · ${period.description}`,
    creator: '모아홈'
  });

  /** 표가 페이지를 넘겨도 관리대상·동과 기간을 각 페이지에서 확인할 수 있게 합니다. */
  function drawHeader() {
    const page = pdf.getCurrentPageInfo().pageNumber;
    if (drawnHeaders.has(page))
      return;
    drawnHeaders.add(page);
    pdf.setFont('Pretendard', 'bold');
    pdf.setFontSize(page === 1 ? 26 : 21);
    pdf.setTextColor(text);
    pdf.text(pageTitle, left, 23);
    pdf.setFontSize(12);
    pdf.setTextColor(primary);
    pdf.text(period.description, left, 34, {
      maxWidth: width
    });
    pdf.setFont('Pretendard', 'normal');
    pdf.setFontSize(10);
    pdf.setTextColor(muted);
    pdf.text('단위 원', right, tableTop - 3, {
      align: 'right'
    });
  }

  /** 과목·월·기간을 같은 금액으로 출력하고 0과 음수는 숫자 그대로 보존합니다. */
  function drawTable(report: ReportDefinition, y: number, widths: number[], bottom: number) {
    drawHeader();
    const values = [...report.rows, ...(report.total ? [report.total] : [])];
    autoTable(pdf, {
      startY: y + 0.5,
      margin: {
        left,
        right: left,
        top: tableTop,
        bottom
      },
      head: [report.columns.map((column) => column.label)],
      body: values.map((row) => row.map((value) => typeof value === 'bigint' ? formatInteger(value) : value)),
      theme: 'plain',
      rowPageBreak: 'avoid',
      styles: tableStyles,
      headStyles: {
        fillColor: header,
        fontStyle: 'bold',
        fontSize: 12
      },
      columnStyles: Object.fromEntries(report.columns.map((column, index) => [index, {
        cellWidth: widths[index],
        halign: column.align ?? 'left'
      }])),
      willDrawPage: drawHeader,
      didDrawPage: (data) => {
        cursor = data.cursor?.y ?? tableTop;
      },
      didParseCell: ({
        cell, row, column, section: part
      }) => {
        if (part === 'head') {
          cell.styles.halign = report.columns[column.index].align ?? 'left';

          return;
        }
        if (report.total && row.index === report.rows.length) {
          cell.styles.fillColor = total;
          cell.styles.fontStyle = 'bold';
        } else if (report.rowKinds?.[row.index] === 'section') {
          cell.styles.fillColor = section;
          cell.styles.fontStyle = 'bold';
        }
        const value = values[row.index][column.index];
        if (typeof value === 'bigint' && value < BigInt(0))
          cell.styles.textColor = negative;
      }
    });
  }

  /** 월별 표를 가능한 한 같은 장에 배치하고, 긴 월은 다음 장에도 월 제목을 붙입니다. */
  function drawMonthlyDetail(detail: ReportDefinition) {
    const groups = new Map<string, { label: string;
amount: bigint;
isSection: boolean }[]>();
    for (const [index, [month, label, amount]] of detail.rows.entries()) {
      const monthLabel = String(month);
      const items = groups.get(monthLabel) ?? [];
      items.push({
        label: String(label),
        amount: amount as bigint,
        isSection: detail.rowKinds?.[index] === 'section'
      });
      groups.set(monthLabel, items);
    }

    const detailPages = new Set<number>();
    const labelHeight = 8;
    const sectionHeadingHeight = 7;
    pageTitle = detail.title;
    cursor += 8;
    for (const [month, rows] of groups) {
      const monthlyTotal = rows.at(-1)!;
      const items = rows.slice(0, -1);
      const hasDetailColumns = detailPages.has(pdf.getCurrentPageInfo().pageNumber);
      autoTable(pdf, {
        startY: cursor + 4,
        margin: {
          top: tableTop,
          left,
          right: left,
          bottom: hasDetailColumns ? 17 : 17 + labelHeight + sectionHeadingHeight
        },
        pageBreak: 'avoid',
        rowPageBreak: 'avoid',
        theme: 'plain',
        head: [[month, month === currentMonthLabel ? '집계 진행 중' : '']],
        body: items.map(({
          label, amount
        }) => [label, formatInteger(amount)]),
        foot: [[monthlyTotal.label, formatInteger(monthlyTotal.amount)]],
        showFoot: 'lastPage',
        footStyles: {
          fillColor: total,
          fontStyle: 'bold'
        },
        styles: tableStyles,
        headStyles: {
          fillColor: section,
          fontStyle: 'bold',
          fontSize: 15,
          cellPadding: 2.3
        },
        columnStyles: {
          0: {
            cellWidth: 122
          },
          1: {
            cellWidth: 54,
            halign: 'right'
          }
        },
        willDrawPage: (data) => {
          const page = pdf.getCurrentPageInfo().pageNumber;
          const hasPageHeader = drawnHeaders.has(page);
          drawHeader();
          if (detailPages.has(page) || !data.cursor)
            return;
          detailPages.add(page);
          pdf.setFont('Pretendard', 'bold');
          pdf.setTextColor(text);
          if (hasPageHeader) {
            pdf.setFontSize(14);
            pdf.text(detail.title, left, data.cursor.y);
            data.cursor.y += sectionHeadingHeight;
          }
          pdf.setFillColor(header);
          pdf.rect(left, data.cursor.y, width, labelHeight, 'F');
          pdf.setFontSize(12);
          pdf.text(detail.columns[1].label, left + 2.2, data.cursor.y + 5.4);
          pdf.text(detail.columns[2].label, right - 2.2, data.cursor.y + 5.4, {
            align: 'right'
          });
          data.cursor.y += labelHeight;
        },
        didDrawPage: (data) => {
          cursor = data.cursor?.y ?? tableTop;
        },
        didParseCell: ({
          cell, row, column, section: part
        }) => {
          if (part === 'head') {
            if (column.index === 1) {
              cell.styles.halign = 'right';
              cell.styles.fontStyle = 'normal';
              cell.styles.fontSize = 11;
              cell.styles.textColor = muted;
            }

            return;
          }
          const item = part === 'foot' ? monthlyTotal : items[row.index];
          if (item.isSection)
            cell.styles.fontStyle = 'bold';
          if (column.index === 1) {
            cell.styles.halign = 'right';
            if (item.amount < BigInt(0))
              cell.styles.textColor = negative;
          }
        }
      });
    }
  }

  const amountColumnCount = period.columns.length - 1;
  const amountWidth = Math.min(54, (width - 48) / amountColumnCount);
  const periodWidths = period.columns.map((_, index) => index === 0 ? width - amountWidth * amountColumnCount : amountWidth);
  drawTable(period, tableTop, periodWidths, 50);
  const pageAfterPeriod = pdf.getNumberOfPages();
  const balanceY = pageAfterPeriod === 1 ? Math.min(cursor + 8, 251) : 251;
  const balance = period.summary[0];
  pdf.setPage(1);
  pdf.setFillColor(section);
  pdf.setDrawColor(border);
  pdf.setLineWidth(0.2);
  pdf.roundedRect(left, balanceY, width, 18, 2.5, 2.5, 'FD');
  pdf.setFont('Pretendard', 'bold');
  pdf.setFontSize(12);
  pdf.setTextColor(text);
  pdf.text(balance.label, left + 5, balanceY + 11);
  pdf.setFontSize(21);
  pdf.setTextColor(typeof balance.value === 'bigint' && balance.value < BigInt(0) ? negative : primary);
  pdf.text(typeof balance.value === 'bigint' ? `${formatInteger(balance.value)}원` : balance.value, right - 5, balanceY + 11.5, {
    align: 'right'
  });

  if (monthly && detail) {
    pdf.setPage(pageAfterPeriod);
    pdf.addPage();
    pageTitle = '월별 내역';
    drawTable(monthly, tableTop, [40, 34, 34, 34, 34], 17);
    drawMonthlyDetail(detail);
  }

  for (let page = 1; page <= pdf.getNumberOfPages(); page++) {
    pdf.setPage(page);
    pdf.setFont('Pretendard', 'normal');
    pdf.setFontSize(10);
    pdf.setTextColor(muted);
    if (page === 1)
      pdf.text(period.note, left, 284, {
        maxWidth: width - 10
      });
    pdf.text(String(page), right, 284, {
      align: 'right'
    });
  }

  return pdf.output('blob');
}
