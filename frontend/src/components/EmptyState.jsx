import { m } from 'framer-motion';
import { DURATION, EASE } from '../motion/tokens';

export default function EmptyState({ icon = '\u{1F50D}', title, description, action, tone, isError = false, heading: Heading = 'h3' }) {
  return (
    <m.div
      role={isError ? 'alert' : undefined}
      className={`empty-state ${tone ? `empty-state--${tone}` : ''}`}
      initial={{ opacity: 0, y: 12 }}
      animate={{ opacity: 1, y: 0 }}
      transition={{ duration: DURATION.slow, ease: EASE }}
    >
      <div className="empty-state__icon" aria-hidden="true">
        {icon}
      </div>
      <Heading>{title}</Heading>
      {description && <p className="small">{description}</p>}
      {action && <div className="row">{action}</div>}
    </m.div>
  );
}
