import React from 'react';
import { render } from '@testing-library/react';
import '@testing-library/jest-dom';
import { axe } from 'jest-axe';
import ManifestGuidance from './manifestGuidance';

describe('Accessibility', () => {
  it('should have no accessibility violations', async () => {
    const { container } = render(<ManifestGuidance />);

    const results = await axe(container);
    expect(results).toHaveNoViolations();
  });
});

describe('Implementation Requirements', () => {
  it('should display the expected guidance message', () => {
    const { container } = render(<ManifestGuidance />);

    const paragraphs = Array.from(container.querySelectorAll('p')).map((p) => p.textContent.replace(/\s+/g, ' ').trim());
    expect(paragraphs).toEqual([
      'Remove unwanted files from your selection, then choose Download Manifest from the Export and Download menu. Upload the manifest to your Velsera account to access and analyze your files.',
      'To open the manifest locally, use a CSV editor such as Modern CSV. Microsoft Excel may truncate long cells that contain many-to-many relationships.',
    ]);
  });

  it('should bold only the Download Manifest and Export and Download menu labels', () => {
    const { container } = render(<ManifestGuidance />);

    expect(Array.from(container.querySelectorAll('strong')).map((label) => label.textContent)).toEqual([
      'Download Manifest',
      'Export and Download',
    ]);
  });
});
