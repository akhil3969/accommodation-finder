/**
 * Who runs this site. Shown in the privacy policy, which must name the data controller
 * and give people a way to reach them (GDPR art. 13).
 *
 * Set VITE_CONTACT_EMAIL before building for real users. Without it the contact link
 * falls back to GitHub issues, which are public: fine for a demo, not for private requests.
 */
export const OPERATOR_NAME = 'Kona Sai Akhil';

const email = import.meta.env.VITE_CONTACT_EMAIL;

export const CONTACT_LABEL = email || 'GitHub issues';
export const CONTACT_URL = email
  ? `mailto:${email}`
  : 'https://github.com/akhil3969/accommodation-finder/issues';
