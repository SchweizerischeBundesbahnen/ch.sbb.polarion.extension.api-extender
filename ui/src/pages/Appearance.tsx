import { useCallback, useEffect, useMemo, useState } from 'react';
import {
  ConfigurationButtons,
  PageLayout,
  type Revision,
  RevisionsTable,
  useConfirm,
} from '@sbb-polarion/react-sbb-polarion';
import { toast } from 'sonner';
import { type AppearanceContent, DEFAULT_NAME, createAppearanceService } from '../services/appearance';
import { getScope } from '../services/scope';
import useRemote from '../services/useRemote';

const TITLE = 'API Extender: Appearance';

const LOADING_ERROR = 'Error occurred loading the data. Be sure Polarion is started and accessible.';

/**
 * Which optional additions the extension shows in the Polarion UI.
 *
 * A project without a setting of its own inherits the one of the repository. It overrides it by saving its own, and
 * goes back to inheriting with "Use the configuration from the Default Repository", which deletes it.
 */
export default function Appearance() {
  const scope = getScope();
  const projectScope = scope !== '';
  const { sendRequest } = useRemote();
  const service = useMemo(() => createAppearanceService(sendRequest), [sendRequest]);
  const { confirm, confirmDialog } = useConfirm();

  /** Null until a read succeeded: a save would otherwise write the defaults over a setting nobody has seen. */
  const [content, setContent] = useState<AppearanceContent | null>(null);
  const [inherited, setInherited] = useState(false);
  const [hasOwnContent, setHasOwnContent] = useState(false);
  const [loadingError, setLoadingError] = useState(false);
  const [showRevisions, setShowRevisions] = useState(false);
  const [revisionsToken, setRevisionsToken] = useState(0);

  const load = useCallback(async () => {
    try {
      const [own, stored] = await Promise.all([
        projectScope ? service.hasOwnContent(scope) : true,
        service.loadContent(scope),
      ]);
      setHasOwnContent(own);
      setInherited(!own);
      setContent(stored);
      setLoadingError(false);
    } catch {
      setLoadingError(true);
    }
  }, [service, scope, projectScope]);

  useEffect(() => {
    void load();
  }, [load]);

  const handleSave = async (toSave: AppearanceContent) => {
    toast.dismiss();
    try {
      if (inherited) {
        if (hasOwnContent) {
          await service.deleteContent(scope);
        }
        await load();
        toast.success('This project now uses the configuration of the Default Repository.');
      } else {
        await service.saveContent(scope, toSave);
        setHasOwnContent(true);
        toast.success('Data successfully saved.');
      }
      setRevisionsToken((token) => token + 1);
    } catch (e) {
      toast.error((e as Error).message);
    }
  };

  const handleCancel = async () => {
    if (await confirm('Are you sure you want to cancel editing and revert all changes made?')) {
      toast.dismiss();
      await load();
    }
  };

  /** Shows other content in the form. It takes effect with the next save. */
  const show = async (loadOther: () => Promise<AppearanceContent>, message: string) => {
    toast.dismiss();
    try {
      setContent(await loadOther());
      setInherited(false);
      toast.success(message);
    } catch {
      setLoadingError(true);
    }
  };

  const handleRevertToDefault = async () => {
    if (await confirm('Are you sure you want to return the default values?')) {
      await show(service.loadDefaultContent, 'Default values loaded. Save the data to apply them.');
    }
  };

  const handleRevertToRevision = (revision: Revision) =>
    show(
      () => service.loadContent(scope, revision.name),
      `Reverted to revision ${revision.name}. Remember to save the configuration.`,
    );

  return (
    <PageLayout title={TITLE}>
      <div className="notifications">{loadingError && <div className="alert alert-error">{LOADING_ERROR}</div>}</div>

      {!content && !loadingError && <p>Loading...</p>}
      {!content && loadingError && (
        <button type="button" className="sbb-btn sbb-btn--control" onClick={() => void load()}>
          Retry
        </button>
      )}

      {content && (
        <div className="appearance-page">
          {projectScope && (
            <label className="appearance-inherit" htmlFor="appearance-inherit">
              <input
                id="appearance-inherit"
                type="checkbox"
                checked={inherited}
                onChange={(e) => setInherited(e.target.checked)}
              />
              Use the configuration from the Default Repository
            </label>
          )}

          <fieldset className="appearance-options" disabled={inherited}>
            <h2 className="align-left">LiveDoc editor</h2>
            <label htmlFor="page-break-paper-size">
              <input
                id="page-break-paper-size"
                type="checkbox"
                checked={content.pageBreakPaperSize}
                onChange={(e) => setContent({ ...content, pageBreakPaperSize: e.target.checked })}
              />
              Display &quot;Paper Size&quot; in the context menu of a page break
            </label>
          </fieldset>

          <ConfigurationButtons
            onSave={() => void handleSave(content)}
            onCancel={() => void handleCancel()}
            onRevertToDefault={() => void handleRevertToDefault()}
            onToggleRevisions={() => setShowRevisions((shown) => !shown)}
            revisionsShown={showRevisions}
          />

          {showRevisions && (
            <RevisionsTable
              name={DEFAULT_NAME}
              scope={scope}
              reloadToken={revisionsToken}
              loadRevisions={service.loadRevisions}
              onRevert={(revision) => void handleRevertToRevision(revision)}
            />
          )}
        </div>
      )}

      {confirmDialog}

      <div className="quick-help">
        <h2 className="align-left">Quick Help</h2>
        <div className="quick-help-text">
          <p>Here you switch on additions to the Polarion user interface. All of them are off by default.</p>
          <h3>Paper size of a page break</h3>
          <p>
            A page break gets a &quot;Paper Size&quot; submenu next to &quot;Orientation&quot;. The selected size
            applies to the section above the page break, for example A3 for a section with a wide table.
          </p>
          <p>
            API Extender only stores the size in the document. To see an effect, you need an exporter which supports it.
          </p>
          <p>
            When you switch the option off, the documents keep the sizes they already have. The submenu appears only
            after Polarion was restarted following the installation of the extension.
          </p>
          <h3>Scope</h3>
          <p>
            What you save in the Default Repository applies to every project which has no configuration of its own. A
            project overrides it on this page in the project.
          </p>
        </div>
      </div>
    </PageLayout>
  );
}
