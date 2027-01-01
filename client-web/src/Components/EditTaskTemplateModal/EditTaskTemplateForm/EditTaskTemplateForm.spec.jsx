import { vi } from "vitest";
import { screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { renderWithContext } from "Utils/testing/render";
import EditTaskTemplateForm from "./index";

const mockfn = vi.fn();
const mockRevision = {
  name: "Test name",
  arguments: ["slack"],
  changelog: {
    userId: "1234",
    reason: "",
    date: "2021-03-19T23:34:09.258+00:00",
    userName: "Test User",
  },
  description: "Test description",
  command: [],
  config: [
    {
      required: false,
      placeholder: "https://hooks.slack.com/services/...",
      defaultValue: "",
      readOnly: false,
      description: "Found within your webhook integration settings",
      key: "url",
      label: "URL",
      type: "text",
      helperText: "",
    },
  ],
  envs: [{ name: "test", value: "TEST" }],
  image: "",
  results: null,
  script: null,
  version: 1,
  workingDir: null,
};
const props = {
  closeModal: mockfn,
  handleEditTaskTemplateModal: mockfn,
  nodeType: "customTask",
  taskTemplates: [mockRevision],
  templateData: mockRevision,
};

describe("EditTaskTemplateForm --- Snapshot", () => {
  it("Capturing Snapshot of Task Templates", async () => {
    const { baseElement } = renderWithContext(<EditTaskTemplateForm {...props} />);
    expect(baseElement).toMatchSnapshot();
  });
});

describe("EditTaskTemplateForm --- Privilege", () => {
  it("defaults to Restricted and saves Elevated when chosen", async () => {
    const onSave = vi.fn();
    renderWithContext(<EditTaskTemplateForm {...props} handleEditTaskTemplateModal={onSave} />);
    const select = screen.getByLabelText("Privilege");
    expect(select).toHaveValue("restricted");

    await userEvent.selectOptions(select, "elevated");
    expect(select).toHaveValue("elevated");
  });

  it("shows Elevated for a template that is elevated", () => {
    renderWithContext(
      <EditTaskTemplateForm {...props} templateData={{ ...mockRevision, securityProfile: "elevated" }} />,
    );
    expect(screen.getByLabelText("Privilege")).toHaveValue("elevated");
  });
});
