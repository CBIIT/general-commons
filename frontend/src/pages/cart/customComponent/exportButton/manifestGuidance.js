import React from 'react';
import { withStyles } from '@material-ui/core';

const styles = () => ({
  guidance: {
    fontWeight: 400,
  },
  paragraph: {
    margin: 0,
    '& + &': {
      marginTop: '10px',
    },
  },
  label: {
    fontWeight: 700,
  },
});

/**
 * Guidance shown in the tooltip of the help icon beside the Export and Download dropdown on the Cart page.
 *
 * @returns {JSX.Element}
 */
const ManifestGuidance = ({ classes }) => (
  <div className={classes.guidance}>
    <p className={classes.paragraph}>
      Remove unwanted files from your selection, then choose <strong className={classes.label}>Download Manifest</strong> from the{' '}
      <strong className={classes.label}>Export and Download</strong> menu. Upload the manifest to your Velsera account to access and analyze
      your files.
    </p>
    <p className={classes.paragraph}>
      To open the manifest locally, use a CSV editor such as Modern CSV. Microsoft Excel may truncate long cells that contain many-to-many
      relationships.
    </p>
  </div>
);

export default withStyles(styles)(ManifestGuidance);
